package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import com.project.assistant.llm.LlmException;

import tools.jackson.databind.JsonNode;

/** 분류 재확인: 같은 문서를 다른 질문으로 한 번 더 물어 답이 다르면 확인 필요로 표시한다. */
@TestPropertySource(properties = "app.understanding.cross-check=true")
class CrossCheckTests extends ApiTestSupport {

	private static final String EXTRACT = "{\"category\":\"견적/주문\",\"confidence\":0.97,\"summary\":\"요약\","
			+ "\"tasks\":[],\"events\":[],\"companies\":[],\"amounts\":[]}";

	private void answerSecond(String secondJson) {
		llm.respondWith((system, user) -> system.contains("[category-check") ? secondJson : EXTRACT);
	}

	@Test
	void differentSecondAnswerLowersConfidenceAndWarns() throws Exception {
		answerSecond("{\"want\":\"날짜 변경\",\"category\":\"일정/약속\"}");

		JsonNode doc = uploadAndWait("m06.eml", sample("mail/m06.eml"));

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.path("category").asString()).isEqualTo("견적/주문");
		assertThat(doc.path("confidence").asDouble()).isLessThan(0.7);
		List<String> reasons = new ArrayList<>();
		doc.path("warnings").forEach(w -> reasons.add(w.path("reason").asString()));
		assertThat(reasons).anyMatch(r -> r.contains("다시 물었더니") && r.contains("일정/약속"));
		assertThat(llm.calls()).hasSize(2);
	}

	@Test
	void sameSecondAnswerKeepsConfidence() throws Exception {
		answerSecond("{\"want\":\"견적\",\"category\":\"견적/주문\"}");

		JsonNode doc = uploadAndWait("m06.eml", sample("mail/m06.eml"));

		assertThat(doc.path("confidence").asDouble()).isGreaterThan(0.9);
		assertThat(doc.path("warnings")).isEmpty();
	}

	@Test
	void failedOrInvalidSecondAnswerIsIgnored() throws Exception {
		llm.respondWith((system, user) -> {
			if (system.contains("[category-check")) {
				throw new LlmException("한도 초과", false);
			}
			return EXTRACT;
		});
		JsonNode failed = uploadAndWait("m06.eml", sample("mail/m06.eml"));
		answerSecond("이건 JSON이 아닙니다");
		JsonNode invalid = uploadAndWait("m07.eml", sample("mail/m07.eml"));

		for (JsonNode doc : new JsonNode[] { failed, invalid }) {
			assertThat(doc.path("status").asString()).isEqualTo("READY");
			assertThat(doc.path("confidence").asDouble()).isGreaterThan(0.9);
		}
	}

	@Test
	void secondAnswerIsCachedSoSameDocumentCostsNoNewCalls() throws Exception {
		answerSecond("{\"want\":\"견적\",\"category\":\"견적/주문\"}");
		byte[] content = sample("mail/m06.eml");

		uploadAndWait("c1.eml", content);
		int afterFirst = llm.calls().size();
		uploadAndWait("c1.eml", content);

		assertThat(afterFirst).isEqualTo(2);
		assertThat(llm.calls()).hasSize(2);
	}

}
