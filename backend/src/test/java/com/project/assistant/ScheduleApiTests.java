package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** 단계 6B: 일정·할 일, 충돌, 빈 시간, .ics. */
class ScheduleApiTests extends ScheduleTestBase {

	@Test
	void createsUpdatesAndDeletesEvents() throws Exception {
		JsonNode made = create("거래처 미팅", "2026-12-08T14:00:00+09:00", "2026-12-08T15:00:00+09:00");
		assertThat(made.path("origin").asString()).isEqualTo("manual");
		assertThat(made.path("syncState").asString()).isEqualTo("LOCAL_ONLY");
		long id = made.path("id").asLong();

		HttpResponse<String> updated = put("/api/events/" + id, event("미팅 변경", "2026-12-09T10:00:00+09:00", null));
		assertThat(updated.statusCode()).isEqualTo(200);
		assertThat(JSON.readTree(updated.body()).path("start").asString()).startsWith("2026-12-09T10:00");
		assertThat(getJson("/api/events").path("total").asInt()).isEqualTo(1);

		assertThat(send(request("/api/events/" + id).DELETE()).statusCode()).isEqualTo(204);
		assertThat(getJson("/api/events").path("total").asInt()).isZero();
		assertThat(send(request("/api/events/" + id).DELETE()).statusCode()).isEqualTo(404);
	}

	@Test
	void rejectsBadInput() throws Exception {
		assertThat(post("/api/events", event(" ", "2026-12-08T14:00:00+09:00", null)).statusCode()).isEqualTo(400);
		HttpResponse<String> backwards = post("/api/events",
				event("a", "2026-12-08T14:00:00+09:00", "2026-12-08T13:00:00+09:00"));
		assertThat(JSON.readTree(backwards.body()).path("code").asString()).isEqualTo("INVALID");
		assertThat(post("/api/tasks", "{\"title\":\"\"}").statusCode()).isEqualTo(400);
		assertThat(send(request("/api/events?from=yesterday").GET()).statusCode()).isEqualTo(400);
		assertThat(send(request("/api/calendar/free-slots?minutes=5").GET()).statusCode()).isEqualTo(400);
		assertThat(send(request("/api/calendar/free-slots").GET()).statusCode()).isEqualTo(400);
	}

	@Test
	void reportsOverlapsButNotTouchingOrAllDay() throws Exception {
		long first = create("A", "2026-12-08T14:00:00+09:00", "2026-12-08T15:00:00+09:00").path("id").asLong();
		JsonNode touching = create("B", "2026-12-08T15:00:00+09:00", null);
		assertThat(touching.path("conflicts").size()).isZero();
		JsonNode allDay = JSON.readTree(post("/api/events",
				"{\"title\":\"종일\",\"start\":\"2026-12-08T00:00:00+09:00\",\"allDay\":true}").body());
		assertThat(allDay.path("conflicts").size()).isZero();

		JsonNode overlapping = create("C", "2026-12-08T14:30:00+09:00", "2026-12-08T14:45:00+09:00");

		assertThat(overlapping.path("conflicts").size()).isEqualTo(1);
		assertThat(overlapping.path("conflicts").get(0).asLong()).isEqualTo(first);
		// 기간 필터는 겹치는 것만
		assertThat(getJson("/api/events?from=2026-12-08T15:00:00%2B09:00&to=2026-12-09T00:00:00%2B09:00")
			.path("total")
			.asInt()).isEqualTo(2);
	}

	@Test
	void findsFreeTimeInsideWorkingHours() throws Exception {
		create("A", "2026-12-08T10:00:00+09:00", "2026-12-08T12:00:00+09:00");
		create("B", "2026-12-08T11:00:00+09:00", "2026-12-08T17:30:00+09:00");

		JsonNode slots = getJson("/api/calendar/free-slots?minutes=60&from=2026-12-08T00:00:00%2B09:00"
				+ "&to=2026-12-09T00:00:00%2B09:00").path("items");

		assertThat(slots.size()).isEqualTo(1);
		assertThat(slots.get(0).path("start").asString()).startsWith("2026-12-08T09:00");
		assertThat(slots.get(0).path("end").asString()).startsWith("2026-12-08T10:00");
	}

	@Test
	void tasksAreSortedByDueAndCanBeCompleted() throws Exception {
		post("/api/tasks", "{\"title\":\"마감 없음\"}");
		post("/api/tasks", "{\"title\":\"늦은 것\",\"due\":\"2026-12-20\"}");
		JsonNode early = JSON.readTree(post("/api/tasks", "{\"title\":\"이른 것\",\"due\":\"2026-12-05\"}").body());

		JsonNode list = getJson("/api/tasks").path("items");
		assertThat(list.get(0).path("title").asString()).isEqualTo("이른 것");
		assertThat(list.get(2).path("title").asString()).isEqualTo("마감 없음");

		long id = early.path("id").asLong();
		assertThat(put("/api/tasks/" + id, "{\"title\":\"이른 것\",\"due\":\"2026-12-05\",\"done\":true}").statusCode())
			.isEqualTo(200);
		assertThat(getJson("/api/tasks?done=true").path("total").asInt()).isEqualTo(1);
		assertThat(send(request("/api/tasks/" + id).DELETE()).statusCode()).isEqualTo(204);
		assertThat(getJson("/api/tasks").path("total").asInt()).isEqualTo(2);
	}

	@Test
	void aiItemsAppearOnlyAfterApproval() throws Exception {
		long documentId = uploadWithEvent();
		assertThat(getJson("/api/events").path("total").asInt()).isZero();
		assertThat(getJson("/api/tasks").path("total").asInt()).isZero();
		JsonNode pending = approval("event", "PENDING");
		long eventId = pending.path("event").path("id").asLong();
		assertThat(put("/api/events/" + eventId, event("x", "2026-12-08T10:00:00+09:00", null)).statusCode())
			.isEqualTo(409);

		assertThat(post("/api/approvals/" + pending.path("id").asLong() + "/approve", "").statusCode()).isEqualTo(200);

		JsonNode listed = getJson("/api/events").path("items").get(0);
		assertThat(listed.path("origin").asString()).isEqualTo("ai");
		assertThat(listed.path("sourceDocumentId").asLong()).isEqualTo(documentId);
		assertThat(listed.path("evidence").asString()).contains("미팅합시다");

		// 지우면 목록과 문서에서 사라지고, 그 승인은 되돌릴 수 없다.
		assertThat(send(request("/api/events/" + eventId).DELETE()).statusCode()).isEqualTo(204);
		assertThat(getJson("/api/documents/" + documentId).path("events").size()).isZero();
		long action = getJson("/api/actions").path("items").get(0).path("id").asLong();
		assertThat(post("/api/actions/" + action + "/undo", "").statusCode()).isEqualTo(409);
	}

	@Test
	void exportsAndImportsIcsWithoutAttendees() throws Exception {
		create("회의, 중요; 확인", "2026-12-08T14:00:00+09:00", "2026-12-08T15:00:00+09:00");
		post("/api/events", "{\"title\":\"" + "아주 긴 제목".repeat(12)
				+ "\",\"start\":\"2026-12-09T00:00:00+09:00\",\"allDay\":true}");

		HttpResponse<String> exported = send(request("/api/calendar/export.ics").GET());

		assertThat(exported.headers().firstValue("Content-Type").orElse("")).startsWith("text/calendar");
		String ics = exported.body();
		assertThat(ics).contains("SUMMARY:회의\\, 중요\\; 확인", "DTSTART:20261208T050000Z",
				"DTSTART;VALUE=DATE:20261209", "DTEND;VALUE=DATE:20261210")
			.doesNotContain("ATTENDEE", "ORGANIZER");
		assertThat(ics.split("\r\n")).allMatch(line -> line.getBytes(StandardCharsets.UTF_8).length <= 75);

		// 우리가 내보낸 것을 다시 넣어도 늘지 않는다.
		assertThat(JSON.readTree(importIcs(ics).body()).path("skippedDuplicates").asInt()).isEqualTo(2);

		String other = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n"
				+ "BEGIN:VEVENT\r\nUID:x1\r\nSUMMARY:외부 일정\r\nDTSTART;TZID=Asia/Seoul:20261210T090000\r\n"
				+ "DTEND;TZID=Asia/Seoul:20261210T100000\r\nATTENDEE:mailto:someone@example.com\r\n"
				+ "BEGIN:VALARM\r\nDESCRIPTION:알림\r\nEND:VALARM\r\nEND:VEVENT\r\n"
				+ "BEGIN:VEVENT\r\nUID:x2\r\nSUMMARY:반복\r\nDTSTART:20261210T000000Z\r\nRRULE:FREQ=WEEKLY\r\nEND:VEVENT\r\n"
				+ "END:VCALENDAR\r\n";
		JsonNode first = JSON.readTree(importIcs(other).body());
		assertThat(first.path("imported").asInt()).isEqualTo(1);
		assertThat(first.path("skipped").asInt()).isEqualTo(1);
		assertThat(JSON.readTree(importIcs(other).body()).path("skippedDuplicates").asInt()).isEqualTo(1);
		JsonNode events = getJson("/api/events").path("items");
		assertThat(events.size()).isEqualTo(3);
		assertThat(events.get(2).path("title").asString()).isEqualTo("외부 일정");
		assertThat(events.get(2).path("note").isMissingNode()).isTrue();

		assertThat(importIcs("그냥 글").statusCode()).isEqualTo(400);
		assertThat(importIcs("BEGIN:VCALENDAR\r\n" + "X".repeat(1024 * 1024)).statusCode()).isEqualTo(413);
	}

	private HttpResponse<String> importIcs(String content) throws Exception {
		String boundary = "----ics";
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.ics\"\r\n"
				+ "Content-Type: text/calendar\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		body.write(content.getBytes(StandardCharsets.UTF_8));
		body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return send(request("/api/calendar/import.ics")
			.header("Content-Type", "multipart/form-data; boundary=" + boundary)
			.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())));
	}

}
