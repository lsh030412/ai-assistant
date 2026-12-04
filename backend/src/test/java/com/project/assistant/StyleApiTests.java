package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class StyleApiTests extends ScheduleTestBase {

	private static final String LEARNED = "{\"rules\":["
			+ "{\"text\":\"끝에 '늘 감사합니다'를 붙인다\",\"company_only\":false,\"evidence\":\"늘 감사합니다\"},"
			+ "{\"text\":\"담당자님으로 부른다\",\"company_only\":true,\"evidence\":\"담당자님\"},"
			+ "{\"text\":\"근거 없는 규칙\",\"company_only\":false,\"evidence\":\"글에 없는 말\"}]}";

	@BeforeEach
	@AfterEach
	void emptyRules() {
		jdbc.update("DELETE FROM style_rules");
	}

	private static String understanding(String company) {
		return "{\"category\":\"문의/요청\",\"confidence\":0.9,\"summary\":\"요약\",\"tasks\":[],\"events\":[],"
				+ "\"companies\":[{\"name\":\"" + company + "\",\"mention\":\"" + company + "\",\"evidence\":\"" + company
				+ " 담당입니다.\"}],\"amounts\":[],\"needs_reply\":true,\"reply_draft\":\"안녕하세요. 확인하겠습니다.\"}";
	}

	private long mail(String company) throws Exception {
		llm.respondWith((system, user) -> system.startsWith("[style-learn") ? LEARNED : understanding(company));
		String eml = "From: a@example.com\r\nSubject: q-" + UUID.randomUUID() + "\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n"
				+ company + " 담당입니다. 단가를 알려 주세요.\r\n";
		return uploadAndWait("q.eml", eml.getBytes(StandardCharsets.UTF_8)).path("id").asLong();
	}

	private JsonNode detail(long id) throws Exception {
		return getJson("/api/documents/" + id);
	}

	private void editDraft(long documentId) throws Exception {
		long approvalId = -1;
		for (JsonNode item : getJson("/api/approvals?type=draft&status=PENDING").path("items")) {
			if (item.path("documentId").asLong() == documentId) {
				approvalId = item.path("id").asLong();
			}
		}
		post("/api/approvals/" + approvalId + "/edit",
				"{\"bodyFinal\":\"담당자님, 안녕하세요. 확인 후 연락드리겠습니다. 늘 감사합니다. 계좌 110-123-456789\"}");
	}

	private JsonNode rules(int expected) throws Exception {
		for (int i = 0; i < 100; i++) {
			JsonNode items = getJson("/api/style-rules").path("items");
			if (items.size() >= expected) {
				return items;
			}
			Thread.sleep(50);
		}
		return getJson("/api/style-rules").path("items");
	}

	private void activate(JsonNode rule) throws Exception {
		assertThat(put("/api/style-rules/" + rule.path("id").asLong(), "{\"active\":true}").statusCode()).isEqualTo(200);
	}

	private String draftPrompt() {
		return llm.calls().get(llm.calls().size() - 1).system();
	}

	@Test
	void editingADraftLearnsRulesThatStartTurnedOff() throws Exception {
		long document = mail("가람상사");

		editDraft(document);
		JsonNode items = rules(2);

		assertThat(items.size()).isEqualTo(2);
		assertThat(items.get(0).path("scope").asString()).isEqualTo("가람상사");
		assertThat(items.get(1).path("scope").isString()).isFalse();
		assertThat(items.get(0).path("active").asBoolean()).isFalse();
		assertThat(items.get(0).path("sourceDocumentId").asLong()).isEqualTo(document);
		assertThat(llm.calls().get(llm.calls().size() - 1).user()).contains("[수정 전]").doesNotContain("110-123-456789");

		// 꺼진 규칙은 쓰이지 않는다.
		long next = mail("가람상사");
		assertThat(draftPrompt()).doesNotContain("[답장 말투 규칙]");
		assertThat(detail(next).path("draft").path("appliedStyleRules").size()).isZero();
	}

	@Test
	void activeRulesFollowTheCompanyAndDeletedRulesStop() throws Exception {
		editDraft(mail("가람상사"));
		JsonNode items = rules(2);
		activate(items.get(0));
		activate(items.get(1));

		long same = mail("가람상사");
		assertThat(draftPrompt()).contains("늘 감사합니다", "담당자님으로 부른다", "[말투 예시]");
		assertThat(detail(same).path("draft").path("appliedStyleRules").size()).isEqualTo(2);

		long other = mail("나무공방");
		assertThat(draftPrompt()).contains("늘 감사합니다").doesNotContain("담당자님으로 부른다", "[말투 예시]");
		assertThat(detail(other).path("draft").path("appliedStyleRules").size()).isEqualTo(1);

		assertThat(send(request("/api/style-rules/" + items.get(0).path("id").asLong()).DELETE()).statusCode())
			.isEqualTo(204);
		mail("가람상사");
		assertThat(draftPrompt()).doesNotContain("담당자님으로 부른다", "[말투 예시]");
		// 이미 만든 초안의 적용 기록은 그대로다.
		assertThat(detail(same).path("draft").path("appliedStyleRules").size()).isEqualTo(2);
	}

	@Test
	void updateAndDeleteRejectBadInput() throws Exception {
		editDraft(mail("가람상사"));
		long id = rules(2).get(0).path("id").asLong();

		assertThat(put("/api/style-rules/" + id, "{}").statusCode()).isEqualTo(400);
		assertThat(put("/api/style-rules/" + id, "{\"text\":\"  \"}").statusCode()).isEqualTo(400);
		assertThat(put("/api/style-rules/" + id, "{\"text\":\"" + "가".repeat(201) + "\"}").statusCode()).isEqualTo(400);
		assertThat(put("/api/style-rules/999999", "{\"active\":true}").statusCode()).isEqualTo(404);
		assertThat(send(request("/api/style-rules/999999").DELETE()).statusCode()).isEqualTo(404);
	}

}
