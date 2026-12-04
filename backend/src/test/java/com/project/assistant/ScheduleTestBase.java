package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import tools.jackson.databind.JsonNode;

/** 일정 테스트의 공통 도우미. 테스트마다 일정·할 일·연결 상태를 비운다. */
abstract class ScheduleTestBase extends ApiTestSupport {

	@BeforeEach
	@AfterEach
	void emptySchedule() {
		jdbc.update("DELETE FROM documents");
		jdbc.update("DELETE FROM approval_items");
		jdbc.update("DELETE FROM events");
		jdbc.update("DELETE FROM tasks");
		jdbc.update("DELETE FROM autonomy_policy");
		jdbc.update("DELETE FROM calendar_account");
	}

	HttpResponse<String> post(String path, String body) throws Exception {
		return send(request(path).header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body)));
	}

	HttpResponse<String> put(String path, String body) throws Exception {
		return send(request(path).header("Content-Type", "application/json")
			.PUT(HttpRequest.BodyPublishers.ofString(body)));
	}

	JsonNode getJson(String path) throws Exception {
		HttpResponse<String> response = send(request(path).GET());
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	static String event(String title, String start, String end) {
		return "{\"title\":\"" + title + "\",\"start\":\"" + start + "\""
				+ (end == null ? "" : ",\"end\":\"" + end + "\"") + "}";
	}

	JsonNode create(String title, String start, String end) throws Exception {
		HttpResponse<String> response = post("/api/events", event(title, start, end));
		assertThat(response.statusCode()).isEqualTo(201);
		return JSON.readTree(response.body());
	}

	/** 분석 결과로 일정과 할 일이 하나씩 승인함에 오른 메일 */
	long uploadWithEvent() throws Exception {
		llm.respondWith("{\"category\":\"일정/약속\",\"confidence\":0.9,\"summary\":\"요약\","
				+ "\"tasks\":[{\"title\":\"자료 준비\",\"due\":\"2026-12-14\",\"evidence\":\"12월 14일까지 자료를 준비해 주세요.\"}],"
				+ "\"events\":[{\"title\":\"미팅\",\"start\":\"2026-12-15T14:00:00+09:00\",\"end\":null,\"all_day\":false,"
				+ "\"location\":null,\"evidence\":\"12월 15일 14시에 미팅합시다.\"}],\"companies\":[],\"amounts\":[],"
				+ "\"needs_reply\":false,\"reply_draft\":null}");
		String mail = "From: a@example.com\r\nSubject: meeting\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n"
				+ "12월 14일까지 자료를 준비해 주세요.\r\n12월 15일 14시에 미팅합시다.\r\n";
		JsonNode doc = uploadAndWait("meeting.eml", mail.getBytes(StandardCharsets.UTF_8));
		assertThat(doc.path("status").asString()).isEqualTo("READY");
		return doc.path("id").asLong();
	}

	JsonNode approval(String type, String status) throws Exception {
		JsonNode items = getJson("/api/approvals?type=" + type + "&status=" + status).path("items");
		assertThat(items.size()).isEqualTo(1);
		return items.get(0);
	}

}
