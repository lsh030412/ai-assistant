package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.project.assistant.llm.LlmException;

import tools.jackson.databind.JsonNode;

/** 클라우드 모델이 호출 한도를 넘으면 예비 모델로 넘어간다. */
class LlmFallbackApiTests extends ApiTestSupport {

	@DynamicPropertySource
	static void fallbacks(DynamicPropertyRegistry registry) {
		registry.add("app.llm.fallback-models", () -> "backup-a,backup-b");
	}

	@BeforeEach
	void emptyLogs() {
		jdbc.update("DELETE FROM llm_logs");
	}

	private JsonNode mail(String subject) throws Exception {
		String eml = "From: buyer@garam.example\r\nSubject: " + subject
				+ "\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n견적 부탁드립니다.\r\n";
		return uploadAndWait("q.eml", eml.getBytes(StandardCharsets.UTF_8));
	}

	private List<String> logs() {
		return jdbc.query("SELECT model_name, success FROM llm_logs ORDER BY id",
				(rs, i) -> rs.getString(1) + (rs.getBoolean(2) ? " 성공" : " 실패"));
	}

	private static LlmException limit() {
		return LlmException.rateLimited("클라우드 LLM 호출 한도를 넘었습니다(HTTP 429).");
	}

	@Test
	void aRateLimitedModelIsReplacedByTheNextOneAtOnce() throws Exception {
		llm.failModel("fake-model", limit());

		JsonNode doc = mail("first");

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(logs()).containsExactly("fake-model 실패", "backup-a 성공");
	}

	@Test
	void aFallbackThatCannotBeUsedIsSkipped() throws Exception {
		llm.failModel("fake-model", limit());
		llm.failModel("backup-a", new LlmException("클라우드 LLM이 요청을 받아들이지 않았습니다(HTTP 404).", false));

		JsonNode doc = mail("second");

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(logs()).containsExactly("fake-model 실패", "backup-a 실패", "backup-b 성공");
	}

	@Test
	void whenEveryModelIsRateLimitedTheDocumentFailsWithTheLimitReason() throws Exception {
		llm.failModel("fake-model", limit());
		llm.failModel("backup-a", limit());
		llm.failModel("backup-b", new LlmException("클라우드 LLM이 요청을 받아들이지 않았습니다(HTTP 404).", false));

		JsonNode doc = mail("third");

		assertThat(doc.path("status").asString()).isEqualTo("FAILED");
		assertThat(doc.path("failureReason").asString()).contains("한도");
		// 모델 3개를 최대 시도 횟수(3)만큼 돈다.
		assertThat(logs()).hasSize(9);
	}

	@Test
	void otherFailuresDoNotSwitchModels() throws Exception {
		llm.failModel("fake-model", new LlmException("클라우드 LLM이 요청을 받아들이지 않았습니다(HTTP 401).", false));

		JsonNode doc = mail("fourth");

		assertThat(doc.path("status").asString()).isEqualTo("FAILED");
		assertThat(logs()).containsExactly("fake-model 실패");
	}

}
