package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** 단계 4: 승인함, 자율 단계, 되돌리기. */
class ApprovalApiTests extends ApiTestSupport {

	private static final String MAIL = "From: a@example.com\r\nSubject: 견적 요청\r\n"
			+ "Content-Type: text/plain; charset=UTF-8\r\n\r\n12월 10일까지 견적서를 보내 주세요.\r\n12월 15일 14시에 미팅합시다.\r\n";

	private static final String DRAFT = "안녕하세요. 견적서는 확인 후 드리겠습니다.";

	@BeforeEach
	@AfterEach
	void defaultAutonomy() {
		jdbc.update("DELETE FROM autonomy_policy");
	}

	private static String model(double confidence, String receipt) {
		return "{\"category\":\"견적/주문\",\"confidence\":" + confidence + ",\"summary\":\"요약\","
				+ "\"tasks\":[{\"title\":\"견적서 보내기\",\"due\":\"2026-12-10\",\"evidence\":\"12월 10일까지 견적서를 보내 주세요.\"}],"
				+ "\"events\":[{\"title\":\"미팅\",\"start\":\"2026-12-15T14:00:00+09:00\",\"end\":null,\"all_day\":false,"
				+ "\"location\":null,\"evidence\":\"12월 15일 14시에 미팅합시다.\"}],\"companies\":[],\"amounts\":[],"
				+ "\"needs_reply\":true,\"reply_draft\":" + JSON.writeValueAsString(DRAFT) + ",\"receipt\":" + receipt
				+ "}";
	}

	private JsonNode uploadMail(double confidence) throws Exception {
		llm.respondWith(model(confidence, "null"));
		JsonNode doc = uploadAndWait("quote.eml", MAIL.getBytes(StandardCharsets.UTF_8));
		assertThat(doc.path("status").asString()).isEqualTo("READY");
		return doc;
	}

	private JsonNode uploadReceipt(long total) throws Exception {
		ocr.respondWith(() -> "다온포장\n2026-11-05\n리본 15 x 5,000\n합계 " + total);
		llm.respondWith("{\"category\":\"서류/증빙\",\"confidence\":0.9,\"summary\":\"요약\",\"tasks\":[],\"events\":[],"
				+ "\"companies\":[],\"amounts\":[],\"needs_reply\":false,\"reply_draft\":null,\"receipt\":"
				+ "{\"vendor\":\"다온포장\",\"date\":\"2026-11-05\",\"total\":" + total
				+ ",\"items\":[{\"name\":\"리본\",\"quantity\":15,\"price\":5000}]}}");
		return uploadAndWait("r04.png", sample("receipts/r04.png"));
	}

	private JsonNode getJson(String path) throws Exception {
		return JSON.readTree(send(request(path).GET()).body());
	}

	private HttpResponse<String> post(String path, String body) throws Exception {
		return send(request(path).header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body)));
	}

	private HttpResponse<String> putAutonomy(String body) throws Exception {
		return send(request("/api/settings/autonomy").header("Content-Type", "application/json")
			.PUT(HttpRequest.BodyPublishers.ofString(body)));
	}

	private List<JsonNode> items(JsonNode doc, String type) throws Exception {
		List<JsonNode> result = new ArrayList<>();
		getJson("/api/approvals?type=" + type).path("items").forEach(item -> {
			if (item.path("documentId").asLong() == doc.path("id").asLong()) {
				result.add(item);
			}
		});
		return result;
	}

	private JsonNode item(JsonNode doc, String type) throws Exception {
		List<JsonNode> found = items(doc, type);
		assertThat(found).hasSize(1);
		return found.get(0);
	}

	private JsonNode actionOf(JsonNode approval) throws Exception {
		for (JsonNode action : getJson("/api/actions").path("items")) {
			if (action.path("approvalId").asLong() == approval.path("id").asLong()) {
				return action;
			}
		}
		throw new AssertionError("실행 이력이 없습니다: " + approval);
	}

	private static String path(JsonNode approval, String verb) {
		return "/api/approvals/" + approval.path("id").asLong() + "/" + verb;
	}

	@Test
	void aiResultsWaitForApprovalByDefault() throws Exception {
		JsonNode doc = uploadMail(0.9);

		assertThat(doc.path("tasks").get(0).path("approvalStatus").asString()).isEqualTo("PENDING");
		assertThat(doc.path("events").get(0).path("approvalStatus").asString()).isEqualTo("PENDING");
		assertThat(item(doc, "task").path("task").path("title").asString()).isEqualTo("견적서 보내기");
		assertThat(item(doc, "task").path("evidence").asString()).contains("견적서를 보내");
		assertThat(item(doc, "event").path("event").path("start").asString()).isEqualTo("2026-12-15T14:00:00+09:00");
		assertThat(item(doc, "draft").path("bodyOriginal").asString()).isEqualTo(DRAFT);
		assertThat(item(doc, "draft").path("status").asString()).isEqualTo("PENDING");
		assertThat(items(doc, "category")).isEmpty();
		assertThat(getJson("/api/settings/autonomy").path("draft").asString()).isEqualTo("APPROVAL");
	}

	@Test
	void editedDraftKeepsBothBodiesAndCanBeUndone() throws Exception {
		JsonNode doc = uploadMail(0.9);
		JsonNode draft = item(doc, "draft");

		HttpResponse<String> response = post(path(draft, "edit"), "{\"bodyFinal\":\"고친 답장입니다.\"}");

		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode edited = JSON.readTree(response.body());
		assertThat(edited.path("status").asString()).isEqualTo("EDITED");
		assertThat(edited.path("bodyOriginal").asString()).isEqualTo(DRAFT);
		assertThat(edited.path("bodyFinal").asString()).isEqualTo("고친 답장입니다.");
		assertThat(post(path(draft, "approve"), "").statusCode()).isEqualTo(409);
		JsonNode action = actionOf(draft);
		assertThat(action.path("kind").asString()).isEqualTo("DRAFT_APPROVED");
		assertThat(action.path("undoable").asBoolean()).isTrue();

		long actionId = action.path("id").asLong();
		HttpResponse<String> undone = post("/api/actions/" + actionId + "/undo", "");

		assertThat(undone.statusCode()).isEqualTo(200);
		assertThat(JSON.readTree(undone.body()).path("undoable").asBoolean()).isFalse();
		assertThat(item(doc, "draft").path("status").asString()).isEqualTo("PENDING");
		assertThat(item(doc, "draft").has("bodyFinal")).isFalse();
		assertThat(post("/api/actions/" + actionId + "/undo", "").statusCode()).isEqualTo(409);
		assertThat(post(path(draft, "approve"), "").statusCode()).isEqualTo(200);
		assertThat(item(doc, "draft").path("bodyFinal").asString()).isEqualTo(DRAFT);
	}

	@Test
	void undoingAnEditRestoresTheTaskAndEvent() throws Exception {
		JsonNode doc = uploadMail(0.9);
		JsonNode task = item(doc, "task");
		JsonNode event = item(doc, "event");

		assertThat(post(path(task, "edit"), "{\"task\":{\"title\":\"견적서 다시\",\"due\":\"2026-12-11\"}}").statusCode())
			.isEqualTo(200);
		assertThat(post(path(event, "edit"),
				"{\"event\":{\"title\":\"전화 회의\",\"start\":\"2026-12-16T10:00:00+09:00\"}}").statusCode())
			.isEqualTo(200);
		assertThat(item(doc, "task").path("task").path("due").asString()).isEqualTo("2026-12-11");
		assertThat(item(doc, "event").path("event").path("title").asString()).isEqualTo("전화 회의");

		post("/api/actions/" + actionOf(task).path("id").asLong() + "/undo", "");
		post("/api/actions/" + actionOf(event).path("id").asLong() + "/undo", "");

		assertThat(item(doc, "task").path("task").path("title").asString()).isEqualTo("견적서 보내기");
		assertThat(item(doc, "task").path("task").path("due").asString()).isEqualTo("2026-12-10");
		assertThat(item(doc, "event").path("event").path("start").asString()).isEqualTo("2026-12-15T14:00:00+09:00");
		assertThat(item(doc, "event").path("status").asString()).isEqualTo("PENDING");
	}

	@Test
	void receiptIsRegisteredOrRejectedAndUndoRestoresIt() throws Exception {
		JsonNode doc = uploadReceipt(75000);
		long receiptId = doc.path("receiptId").asLong();
		JsonNode approval = item(doc, "receipt");

		assertThat(post(path(approval, "approve"), "").statusCode()).isEqualTo(200);
		assertThat(getJson("/api/receipts/" + receiptId).path("status").asString()).isEqualTo("REGISTERED");
		post("/api/actions/" + actionOf(approval).path("id").asLong() + "/undo", "");
		assertThat(getJson("/api/receipts/" + receiptId).path("status").asString()).isEqualTo("PENDING");

		assertThat(post(path(approval, "edit"), "{\"receipt\":{\"vendor\":\"다온\"}}").statusCode()).isEqualTo(400);
		assertThat(item(doc, "receipt").path("status").asString()).isEqualTo("PENDING");
		assertThat(post(path(approval, "reject"), "").statusCode()).isEqualTo(200);
		assertThat(getJson("/api/receipts/" + receiptId).path("status").asString()).isEqualTo("REJECTED");
	}

	@Test
	void lowConfidenceCategoryCanBeCorrected() throws Exception {
		JsonNode doc = uploadMail(0.5);
		JsonNode approval = item(doc, "category");
		assertThat(approval.path("suggestedCategory").asString()).isEqualTo("견적/주문");

		assertThat(post(path(approval, "edit"), "{\"category\":\"없는 분류\"}").statusCode()).isEqualTo(400);
		assertThat(post(path(approval, "edit"), "{\"category\":\"문의/요청\"}").statusCode()).isEqualTo(200);
		assertThat(getJson("/api/documents/" + doc.path("id").asLong()).path("category").asString())
			.isEqualTo("문의/요청");

		post("/api/actions/" + actionOf(approval).path("id").asLong() + "/undo", "");
		assertThat(getJson("/api/documents/" + doc.path("id").asLong()).path("category").asString())
			.isEqualTo("견적/주문");
	}

	@Test
	void autoAndNotifyProcessImmediatelyAndAreLogged() throws Exception {
		assertThat(putAutonomy("{\"task\":\"AUTO\",\"draft\":\"NOTIFY\"}").statusCode()).isEqualTo(200);

		JsonNode doc = uploadMail(0.9);

		assertThat(item(doc, "task").path("status").asString()).isEqualTo("APPROVED");
		assertThat(actionOf(item(doc, "task")).path("autonomy").asString()).isEqualTo("AUTO");
		assertThat(item(doc, "draft").path("status").asString()).isEqualTo("APPROVED");
		assertThat(actionOf(item(doc, "draft")).path("autonomy").asString()).isEqualTo("NOTIFY");
		assertThat(item(doc, "event").path("status").asString()).isEqualTo("PENDING");
	}

	@Test
	void receiptWithWarningsWaitsEvenWhenAutomatic() throws Exception {
		putAutonomy("{\"receipt\":\"AUTO\"}");

		JsonNode doc = uploadReceipt(70000);

		assertThat(item(doc, "receipt").path("status").asString()).isEqualTo("PENDING");
	}

	@Test
	void errors() throws Exception {
		assertThat(send(request("/api/approvals?type=mail").GET()).statusCode()).isEqualTo(400);
		assertThat(post("/api/approvals/999999999/approve", "").statusCode()).isEqualTo(404);
		assertThat(post("/api/actions/999999999/undo", "").statusCode()).isEqualTo(404);
		assertThat(putAutonomy("{\"task\":\"ALWAYS\"}").statusCode()).isEqualTo(400);
		assertThat(putAutonomy("{\"mail\":\"AUTO\"}").statusCode()).isEqualTo(400);
		JsonNode doc = uploadMail(0.9);
		assertThat(post(path(item(doc, "draft"), "edit"), "{\"category\":\"기타\"}").statusCode()).isEqualTo(400);
	}

	/** 계약: 메일이 나가는 길은 사람이 누르는 답장 보내기 하나다. SMTP도, 다른 보내기 경로도 없어야 한다. */
	@Test
	void theOnlyWayToSendMailIsTheReplyButton() throws Exception {
		try (Stream<Path> files = Files.walk(Path.of("src", "main", "java"))) {
			for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
				String source = Files.readString(file);
				assertThat(source).as(file.toString())
					.doesNotContain("Transport")
					.doesNotContain("MailSender")
					.doesNotContain("smtp")
					.doesNotContainPattern("Mapping\\((?!\"/api/approvals/\\{id\\}/send\"|\"/api/slack/)[^)]*send");
				// 보내기를 부르는 곳은 승인함 컨트롤러뿐이다. 자동 승인이나 에이전트 도구에서는 부르지 않는다.
				if (!file.endsWith("ApprovalController.java")) {
					assertThat(source).as(file.toString()).doesNotContain("sendReply(document, text)");
				}
			}
		}
	}

}
