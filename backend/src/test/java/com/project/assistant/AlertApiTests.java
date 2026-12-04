package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.project.assistant.common.Zones;
import com.project.assistant.llm.LlmException;

import tools.jackson.databind.JsonNode;

class AlertApiTests extends ScheduleTestBase {

	@BeforeEach
	@AfterEach
	void emptyAlerts() {
		jdbc.update("DELETE FROM alerts");
		jdbc.update("DELETE FROM briefings");
	}

	private static LocalDate today() {
		return LocalDate.now(Zones.KST);
	}

	private long task(String title, LocalDate due) throws Exception {
		HttpResponse<String> response = post("/api/tasks", "{\"title\":\"" + title + "\",\"due\":\"" + due + "\"}");
		assertThat(response.statusCode()).isEqualTo(201);
		return JSON.readTree(response.body()).path("id").asLong();
	}

	private int scan() throws Exception {
		HttpResponse<String> response = post("/api/alerts/scan", "");
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body()).path("created").asInt();
	}

	private JsonNode alerts(String status) throws Exception {
		return getJson("/api/alerts?status=" + status).path("items");
	}

	private HttpResponse<String> snooze(long id, OffsetDateTime until) throws Exception {
		return post("/api/alerts/" + id + "/snooze", "{\"until\":\"" + until + "\"}");
	}

	@Test
	void scanCreatesOnceAndFinishedWorkLeavesTheList() throws Exception {
		long id = task("견적 보내기", today());
		task("먼 일", today().plusDays(9));

		assertThat(scan()).isEqualTo(1);
		assertThat(scan()).isZero();
		JsonNode alert = alerts("ACTIVE").get(0);
		assertThat(alert.path("kind").asString()).isEqualTo("DEADLINE");
		assertThat(alert.path("priority").asInt()).isEqualTo(90);
		assertThat(alert.path("targetId").asLong()).isEqualTo(id);

		put("/api/tasks/" + id, "{\"title\":\"견적 보내기\",\"due\":\"" + today() + "\",\"done\":true}");

		assertThat(getJson("/api/alerts").path("total").asInt()).isZero();
		assertThat(alerts("DONE").size()).isEqualTo(1);
		assertThat(snooze(alert.path("id").asLong(), OffsetDateTime.now().plusHours(1)).statusCode()).isEqualTo(409);

		// 다시 안 끝낸 것으로 바꾸면 다시 오른다.
		put("/api/tasks/" + id, "{\"title\":\"견적 보내기\",\"due\":\"" + today() + "\",\"done\":false}");
		assertThat(scan()).isEqualTo(1);
	}

	@Test
	void snoozedAlertsComeBackWhenTheTimePasses() throws Exception {
		task("미루기", today());
		long id = alerts("ACTIVE").get(0).path("id").asLong();

		assertThat(snooze(id, OffsetDateTime.now().minusMinutes(1)).statusCode()).isEqualTo(400);
		assertThat(snooze(999999, OffsetDateTime.now().plusHours(1)).statusCode()).isEqualTo(404);
		HttpResponse<String> response = snooze(id, OffsetDateTime.now().plusHours(2));
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(JSON.readTree(response.body()).path("status").asString()).isEqualTo("SNOOZED");
		assertThat(alerts("ACTIVE").size()).isZero();
		assertThat(alerts("SNOOZED").size()).isEqualTo(1);
		assertThat(scan()).isZero();

		jdbc.update("UPDATE alerts SET snoozed_until = now() - interval '1 minute'");

		assertThat(alerts("ACTIVE").size()).isEqualTo(1);
		assertThat(send(request("/api/alerts?status=NOPE").GET()).statusCode()).isEqualTo(400);
	}

	@Test
	void unansweredMailIsAlertedUntilItsDraftIsConfirmed() throws Exception {
		llm.respondWith("{\"category\":\"문의/요청\",\"confidence\":0.9,\"summary\":\"요약\",\"tasks\":[],\"events\":[],"
				+ "\"companies\":[],\"amounts\":[],\"needs_reply\":true,\"reply_draft\":\"안녕하세요.\"}");
		String mail = "From: secret-sender@example.com\r\nSubject: price\r\nDate: Mon, 01 Jun 2026 10:00:00 +0900\r\n"
				+ "Content-Type: text/plain; charset=UTF-8\r\n\r\n단가를 알려 주세요.\r\n";
		uploadAndWait("price.eml", mail.getBytes(StandardCharsets.UTF_8));

		JsonNode alert = alerts("ACTIVE").get(0);
		assertThat(alert.path("kind").asString()).isEqualTo("UNANSWERED");
		assertThat(alert.path("title").asString()).isEqualTo("price");

		post("/api/approvals/" + approval("draft", "PENDING").path("id").asLong() + "/approve", "");
		assertThat(alerts("ACTIVE").size()).isZero();
	}

	@Test
	void briefingTextComesFromTheModelAndIsReusedUntilTheTargetsChange() throws Exception {
		task("리본 입고 확인", today());
		llm.reset();
		llm.respondWith("{\"text\":\"오늘은 리본 입고 확인이 급합니다.\"}");

		JsonNode first = getJson("/api/briefing/today");
		JsonNode second = getJson("/api/briefing/today");

		assertThat(first.path("source").asString()).isEqualTo("llm");
		assertThat(second.path("text").asString()).isEqualTo("오늘은 리본 입고 확인이 급합니다.");
		assertThat(llm.calls()).hasSize(1);
		assertThat(llm.calls().get(0).user()).contains("[마감] 리본 입고 확인 | 마감");
		assertThat(first.path("counts").path("dueToday").asInt()).isEqualTo(1);
		assertThat(first.path("alerts").size()).isEqualTo(1);

		create("오늘 방문", today() + "T23:00:00+09:00", null);
		getJson("/api/briefing/today");
		assertThat(llm.calls()).hasSize(2);
		assertThat(llm.calls().get(1).user()).contains("[오늘 일정] 23:00 오늘 방문");
	}

	@Test
	void briefingFallsBackToARuleSentenceAndSkipsTheModelWhenThereIsNothing() throws Exception {
		JsonNode empty = getJson("/api/briefing/today");
		assertThat(empty.path("source").asString()).isEqualTo("rule");
		assertThat(llm.calls()).isEmpty();

		task("실패해도", today());
		llm.respondWith((system, user) -> {
			throw new LlmException("한도", false);
		});

		JsonNode failed = getJson("/api/briefing/today");

		assertThat(failed.path("source").asString()).isEqualTo("rule");
		assertThat(failed.path("text").asString()).startsWith("마감 임박 1건");
	}

}
