package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import tools.jackson.databind.JsonNode;

/** 사람이 누르면 답장 초안을 Gmail로 보낸다. */
class ReplySendApiTests extends ApiTestSupport {

	private static final String MAIL = "From: =?UTF-8?B?7IaQ64uY?= <buyer@example.com>\r\nSubject: quote\r\n"
			+ "Message-ID: <q1@example.com>\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n견적 부탁드립니다.\r\n";

	private static final String DRAFT = "안녕하세요. 확인 후 드리겠습니다.";

	@Autowired
	private FakeGmailGateway gmail;

	@BeforeEach
	@AfterEach
	void reset() {
		gmail.reset();
		jdbc.update("DELETE FROM gmail_account");
		jdbc.update("DELETE FROM documents WHERE source = 'gmail'");
		jdbc.update("DELETE FROM autonomy_policy");
		llm.respondWith("{\"category\":\"견적/주문\",\"confidence\":0.9,\"summary\":\"요약\",\"tasks\":[],\"events\":[],"
				+ "\"companies\":[],\"amounts\":[],\"needs_reply\":true,\"reply_draft\":" + JSON.writeValueAsString(DRAFT)
				+ ",\"receipt\":null}");
	}

	private JsonNode getJson(String path) throws Exception {
		return JSON.readTree(send(request(path).GET()).body());
	}

	private HttpResponse<String> post(String path, String body) throws Exception {
		return send(request(path).header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body)));
	}

	private void connect() throws Exception {
		String url = getJson("/api/gmail/connect").path("authUrl").asString();
		send(request("/api/gmail/callback?code=good-code&state=" + url.substring(url.indexOf("state=") + 6)).GET());
	}

	/** 메일 한 통을 Gmail에서 가져와 그 문서의 초안 승인 항목을 돌려준다. */
	private JsonNode gmailDraft() throws Exception {
		connect();
		gmail.add("m-send", MAIL);
		post("/api/gmail/sync", "");
		long id = jdbc.queryForObject("SELECT id FROM documents WHERE external_id = 'm-send'", Long.class);
		long deadline = System.currentTimeMillis() + 15_000;
		while (!getJson("/api/documents/" + id).path("status").asString().equals("READY")
				&& System.currentTimeMillis() < deadline) {
			Thread.sleep(50);
		}
		return draftOf(id);
	}

	private JsonNode draftOf(long documentId) throws Exception {
		for (JsonNode item : getJson("/api/approvals?type=draft").path("items")) {
			if (item.path("documentId").asLong() == documentId) {
				return item;
			}
		}
		throw new AssertionError("초안이 없습니다");
	}

	private HttpResponse<String> sendReply(JsonNode draft, String to, String body) throws Exception {
		return post("/api/approvals/" + draft.path("id").asLong() + "/send",
				"{\"to\":" + JSON.writeValueAsString(to) + ",\"bodyFinal\":" + JSON.writeValueAsString(body) + "}");
	}

	private static String code(HttpResponse<String> response) {
		return JSON.readTree(response.body()).path("code").asString();
	}

	@Test
	void sendsTheShownBodyToTheOriginalSender() throws Exception {
		JsonNode draft = gmailDraft();
		assertThat(draft.path("sendTo").asString()).isEqualTo("buyer@example.com");
		assertThat(draft.path("sendReady").asBoolean()).isTrue();
		assertThat(getJson("/api/gmail/status").path("canSend").asBoolean()).isTrue();

		HttpResponse<String> response = sendReply(draft, "buyer@example.com", "내일 견적 드리겠습니다.");

		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode sent = JSON.readTree(response.body());
		assertThat(sent.path("status").asString()).isEqualTo("EDITED");
		assertThat(sent.path("bodyFinal").asString()).isEqualTo("내일 견적 드리겠습니다.");
		assertThat(sent.path("sentAt").asString()).isNotEmpty();
		assertThat(gmail.sent()).hasSize(1);
		MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()),
				new ByteArrayInputStream(gmail.sent().get(0)));
		assertThat(mail.getRecipients(Message.RecipientType.TO)).extracting(Object::toString)
			.containsExactly("buyer@example.com");
		assertThat(mail.getAllRecipients()).hasSize(1);
		assertThat(mail.getSubject()).isEqualTo("Re: quote");
		assertThat(mail.getHeader("In-Reply-To", null)).isEqualTo("<q1@example.com>");
		assertThat(mail.getContent().toString().strip()).isEqualTo("내일 견적 드리겠습니다.");
	}

	@Test
	void aSentMailCannotBeUndoneOrSentAgain() throws Exception {
		JsonNode draft = gmailDraft();
		sendReply(draft, "buyer@example.com", DRAFT);

		assertThat(sendReply(draft, "buyer@example.com", DRAFT).statusCode()).isEqualTo(409);
		JsonNode action = null;
		for (JsonNode a : getJson("/api/actions").path("items")) {
			if (a.path("approvalId").asLong() == draft.path("id").asLong()) {
				action = a;
			}
		}
		assertThat(action.path("kind").asString()).isEqualTo("DRAFT_SENT");
		assertThat(action.path("summary").asString()).contains("buyer@example.com");
		assertThat(action.path("undoable").asBoolean()).isFalse();
		assertThat(post("/api/actions/" + action.path("id").asLong() + "/undo", "").statusCode()).isEqualTo(409);
		assertThat(gmail.sent()).hasSize(1);
	}

	@Test
	void approvingNeverSends() throws Exception {
		JsonNode draft = gmailDraft();

		assertThat(post("/api/approvals/" + draft.path("id").asLong() + "/approve", "").statusCode()).isEqualTo(200);

		assertThat(gmail.sent()).isEmpty();
	}

	@Test
	void automaticApprovalNeverSends() throws Exception {
		jdbc.update("INSERT INTO autonomy_policy (action_type, level) VALUES ('draft', 'AUTO')");

		JsonNode draft = gmailDraft();

		assertThat(draft.path("status").asString()).isEqualTo("APPROVED");
		assertThat(draft.has("sentAt")).isFalse();
		assertThat(gmail.sent()).isEmpty();
	}

	/** 화면에 보인 받는 사람과 서버가 아는 사람이 다르면 보내지 않는다. 받는 사람을 바꿔 넣을 수 없다. */
	@Test
	void refusesAnyOtherRecipient() throws Exception {
		JsonNode draft = gmailDraft();

		assertThat(sendReply(draft, "someone@else.example", DRAFT).statusCode()).isEqualTo(400);
		assertThat(sendReply(draft, "buyer@example.com", "  ").statusCode()).isEqualTo(400);

		assertThat(gmail.sent()).isEmpty();
	}

	@Test
	void uploadedMailHasNoWayToBeSent() throws Exception {
		connect();
		JsonNode doc = uploadAndWait("quote.eml", MAIL.getBytes(StandardCharsets.UTF_8));
		JsonNode draft = draftOf(doc.path("id").asLong());

		assertThat(draft.has("sendTo")).isFalse();
		HttpResponse<String> response = sendReply(draft, "buyer@example.com", DRAFT);
		assertThat(response.statusCode()).isEqualTo(409);
		assertThat(code(response)).isEqualTo("NOT_SENDABLE");
		assertThat(gmail.sent()).isEmpty();
	}

	@Test
	void withoutSendPermissionItAsksToReconnect() throws Exception {
		gmail.grantReadOnly();
		JsonNode draft = gmailDraft();

		assertThat(draft.path("sendReady").asBoolean()).isFalse();
		HttpResponse<String> response = sendReply(draft, "buyer@example.com", DRAFT);
		assertThat(response.statusCode()).isEqualTo(409);
		assertThat(code(response)).isEqualTo("GMAIL_SEND_NOT_ALLOWED");
		assertThat(gmail.sent()).isEmpty();
	}

	@Test
	void aFailedSendLeavesTheDraftWaiting() throws Exception {
		JsonNode draft = gmailDraft();
		gmail.failSend();

		HttpResponse<String> response = sendReply(draft, "buyer@example.com", DRAFT);

		assertThat(response.statusCode()).isEqualTo(503);
		assertThat(code(response)).isEqualTo("GMAIL_SEND_FAILED");
		JsonNode after = draftOf(draft.path("documentId").asLong());
		assertThat(after.path("status").asString()).isEqualTo("PENDING");
		assertThat(after.has("sentAt")).isFalse();
	}

}
