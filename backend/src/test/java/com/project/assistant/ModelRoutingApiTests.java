package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class ModelRoutingApiTests extends ScheduleTestBase {

	private static final String RESULT = "{\"category\":\"문의/요청\",\"confidence\":0.9,\"summary\":\"요약\",\"tasks\":[],"
			+ "\"events\":[],\"companies\":[],\"amounts\":[],\"needs_reply\":false,\"reply_draft\":null}";

	@BeforeEach
	void emptyLogs() {
		jdbc.update("DELETE FROM llm_logs");
		jdbc.update("UPDATE model_settings SET mode = 'auto'");
	}

	private JsonNode mail(String body) throws Exception {
		llm.respondWith((system, user) -> RESULT);
		localLlm.respondWith((system, user) -> RESULT);
		String eml = "From: buyer@garam.example\r\nSubject: q-" + UUID.randomUUID()
				+ "\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n" + body + "\r\n";
		return uploadAndWait("q.eml", eml.getBytes(StandardCharsets.UTF_8));
	}

	private void mode(String mode) throws Exception {
		assertThat(put("/api/settings/model", "{\"mode\":\"" + mode + "\"}").statusCode()).isEqualTo(200);
	}

	@Test
	void autoSendsSensitiveDocumentsOnlyToTheLocalModel() throws Exception {
		JsonNode sensitive = mail("급여 이체 계좌는 110-123-456789 입니다.");

		assertThat(sensitive.path("processedBy").asString()).isEqualTo("local");
		assertThat(llm.calls()).isEmpty();
		assertThat(localLlm.calls().get(0).user()).contains("110-123-456789");

		JsonNode normal = mail("견적 부탁드립니다. 연락처는 010-1234-5678 입니다.");

		assertThat(normal.path("processedBy").asString()).isEqualTo("cloud");
		assertThat(llm.calls().get(0).user()).contains("[전화1]", "[보낸 사람] [메일")
			.doesNotContain("010-1234-5678", "buyer@garam.example");

		JsonNode logs = getJson("/api/llm-logs");
		assertThat(logs.path("total").asInt()).isEqualTo(2);
		assertThat(logs.path("items").get(0).path("model").asString()).isEqualTo("cloud");
		assertThat(logs.path("items").get(0).path("masked").asBoolean()).isTrue();
		assertThat(logs.path("items").get(0).path("purpose").asString()).isEqualTo("understanding");
		assertThat(logs.path("items").get(1).path("model").asString()).isEqualTo("local");
		assertThat(logs.path("items").get(1).path("masked").asBoolean()).isFalse();
	}

	@Test
	void aSensitiveDocumentFailsRatherThanFallingBackToTheCloud() throws Exception {
		localLlm.down();

		JsonNode document = mail("비밀번호를 알려 드립니다.");

		assertThat(document.path("status").asString()).isEqualTo("FAILED");
		assertThat(llm.calls()).isEmpty();
		assertThat(getJson("/api/llm-logs").path("items").get(0).path("success").asBoolean()).isFalse();
		assertThat(getJson("/api/settings/model").path("localAvailable").asBoolean()).isFalse();
	}

	@Test
	void modeChangesApplyToTheNextCall() throws Exception {
		mode("local");
		assertThat(mail("일반 문의입니다.").path("processedBy").asString()).isEqualTo("local");

		mode("cloud");
		assertThat(mail("대외비 문의입니다.").path("processedBy").asString()).isEqualTo("cloud");

		assertThat(getJson("/api/settings/model").path("mode").asString()).isEqualTo("cloud");
		assertThat(put("/api/settings/model", "{\"mode\":\"fast\"}").statusCode()).isEqualTo(400);
		assertThat(put("/api/settings/model", "{}").statusCode()).isEqualTo(400);
	}

	@Test
	void localModeDoesNotSendImagesToTheOcrService() throws Exception {
		mode("local");

		JsonNode document = uploadAndWait("r01.png", sample("receipts/r01.png"));

		assertThat(document.path("status").asString()).isEqualTo("FAILED");
		assertThat(ocr.calls()).isZero();
	}

}
