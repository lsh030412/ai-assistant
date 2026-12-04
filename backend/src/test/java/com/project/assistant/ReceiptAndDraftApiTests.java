package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.project.assistant.ocr.OcrException;

import tools.jackson.databind.JsonNode;

/** 단계 3: 이미지 글자 읽기, 영수증, 답장 초안. */
class ReceiptAndDraftApiTests extends ApiTestSupport {

	private static final String OCR_TEXT = "다온포장\n거래일시 2026-11-05\n새틴 리본 25mm 15 x 5,000 75,000\n합계 75,000원";

	private static String model(boolean needsReply, String draft, String receipt) {
		return "{\"category\":\"서류/증빙\",\"confidence\":0.9,\"summary\":\"요약\",\"tasks\":[],\"events\":[],"
				+ "\"companies\":[],\"amounts\":[],\"needs_reply\":" + needsReply + ",\"reply_draft\":"
				+ (draft == null ? "null" : JSON.writeValueAsString(draft)) + ",\"receipt\":" + receipt + "}";
	}

	private static String receipt(long total) {
		return "{\"vendor\":\"다온포장\",\"date\":\"2026-11-05\",\"total\":" + total
				+ ",\"items\":[{\"name\":\"새틴 리본 25mm\",\"quantity\":15,\"price\":5000}]}";
	}

	/** 다른 테스트와 내용이 겹치지 않는 PNG */
	private static byte[] png() throws Exception {
		return sample("receipts/r01.png");
	}

	private JsonNode uploadReceipt(String receiptJson) throws Exception {
		ocr.respondWith(() -> OCR_TEXT);
		llm.respondWith(model(false, null, receiptJson));
		return uploadAndWait("r01.png", png());
	}

	private JsonNode getJson(String path) throws Exception {
		return JSON.readTree(send(request(path).GET()).body());
	}

	private HttpResponse<String> put(long id, String body) throws Exception {
		return send(request("/api/receipts/" + id).header("Content-Type", "application/json")
			.PUT(HttpRequest.BodyPublishers.ofString(body)));
	}

	private static List<String> fields(JsonNode warnings) {
		List<String> fields = new ArrayList<>();
		warnings.forEach(w -> fields.add(w.path("field").asString()));
		return fields;
	}

	@Test
	void receiptImageIsReadAnalysedAndStored() throws Exception {
		JsonNode doc = uploadReceipt(receipt(75000));

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.path("rawText").asString()).isEqualTo(OCR_TEXT);
		assertThat(llm.calls().get(0).user()).contains("새틴 리본 25mm");
		long id = doc.path("receiptId").asLong();
		JsonNode receipt = getJson("/api/receipts/" + id);
		assertThat(receipt.path("status").asString()).isEqualTo("PENDING");
		assertThat(receipt.path("sourceDocumentId").asLong()).isEqualTo(doc.path("id").asLong());
		assertThat(receipt.path("vendor").asString()).isEqualTo("다온포장");
		assertThat(receipt.path("date").asString()).isEqualTo("2026-11-05");
		assertThat(receipt.path("total").asLong()).isEqualTo(75000);
		assertThat(receipt.path("items").get(0).path("price").asLong()).isEqualTo(5000);
		assertThat(receipt.path("warnings")).isEmpty();
		JsonNode list = getJson("/api/receipts");
		assertThat(list.path("total").asInt()).isEqualTo(list.path("items").size());
		assertThat(list.path("items").get(0).path("id").asLong()).isEqualTo(id);
	}

	@Test
	void mismatchedTotalIsKeptAsReadAndWarned() throws Exception {
		JsonNode doc = uploadReceipt(receipt(70000));

		JsonNode receipt = getJson("/api/receipts/" + doc.path("receiptId").asLong());

		assertThat(receipt.path("total").asLong()).isEqualTo(70000);
		assertThat(fields(receipt.path("warnings"))).containsExactly("total");
	}

	@Test
	void unreadableValuesAreWarned() throws Exception {
		JsonNode doc = uploadReceipt("{\"vendor\":null,\"date\":\"11월 5일\",\"total\":null,\"items\":[]}");

		JsonNode receipt = getJson("/api/receipts/" + doc.path("receiptId").asLong());

		assertThat(fields(receipt.path("warnings"))).containsExactlyInAnyOrder("vendor", "date", "total", "items");
	}

	@Test
	void receiptCanBeCorrectedAndWarningsAreRecalculated() throws Exception {
		long id = uploadReceipt(receipt(70000)).path("receiptId").asLong();

		HttpResponse<String> response = put(id, "{\"vendor\":\"다온포장\",\"date\":\"2026-11-05\",\"total\":75000,"
				+ "\"items\":[{\"name\":\"새틴 리본\",\"quantity\":15,\"price\":5000}]}");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(JSON.readTree(response.body()).path("warnings")).isEmpty();
		assertThat(getJson("/api/receipts/" + id).path("total").asLong()).isEqualTo(75000);
		// 빠진 값은 비운다
		JsonNode emptied = JSON.readTree(put(id, "{\"vendor\":\"다온포장\"}").body());
		assertThat(emptied.has("total")).isFalse();
		assertThat(fields(emptied.path("warnings"))).contains("total", "date", "items");
	}

	/** 할인 줄은 단가가 음수다. 버리지 않고 품목 합에 넣는다. */
	@Test
	void discountLinesKeepTheirNegativePrice() throws Exception {
		String read = "{\"vendor\":\"다온편의점\",\"date\":\"2026-11-05\",\"total\":3000,\"items\":["
				+ "{\"name\":\"헛개차\",\"quantity\":2,\"price\":2500},"
				+ "{\"name\":\"상품 할인\",\"quantity\":1,\"price\":\"-2,000\"}]}";
		long id = uploadReceipt(read).path("receiptId").asLong();

		JsonNode receipt = getJson("/api/receipts/" + id);
		assertThat(receipt.path("items").get(1).path("price").asLong()).isEqualTo(-2000);
		assertThat(receipt.path("warnings")).isEmpty();
		assertThat(put(id, "{\"total\":3000,\"items\":[{\"name\":\"할인\",\"quantity\":1,\"price\":-2000}]}").statusCode())
			.isEqualTo(200);
	}

	/** 단가 칸이 없는 영수증: 금액을 단가로 베껴도 서버가 수량으로 나눈다. */
	@Test
	void unitPriceIsWorkedOutFromTheLineAmount() throws Exception {
		String read = "{\"vendor\":\"다온편의점\",\"date\":\"2026-11-05\",\"total\":3000,\"items\":["
				+ "{\"name\":\"헛개차\",\"quantity\":2,\"price\":5000,\"amount\":5000},"
				+ "{\"name\":\"상품 할인\",\"price\":null,\"amount\":\"-2,000\"}]}";
		JsonNode receipt = getJson("/api/receipts/" + uploadReceipt(read).path("receiptId").asLong());

		assertThat(receipt.path("items").get(0).path("price").asLong()).isEqualTo(2500);
		assertThat(receipt.path("items").get(1).path("quantity").asLong()).isEqualTo(1);
		assertThat(receipt.path("items").get(1).path("price").asLong()).isEqualTo(-2000);
		assertThat(receipt.path("warnings")).isEmpty();
	}

	@Test
	void receiptErrors() throws Exception {
		long id = uploadReceipt(receipt(75000)).path("receiptId").asLong();

		assertThat(put(id, "{\"total\":-1}").statusCode()).isEqualTo(400);
		assertThat(put(id, "{\"date\":\"어제\"}").statusCode()).isEqualTo(400);
		assertThat(put(id, "{\"items\":[{\"name\":\"\",\"quantity\":1,\"price\":1}]}").statusCode()).isEqualTo(400);
		assertThat(put(999999999, "{}").statusCode()).isEqualTo(404);
		assertThat(send(request("/api/receipts/999999999").GET()).statusCode()).isEqualTo(404);
		jdbc.update("UPDATE receipts SET status = 'REGISTERED' WHERE id = ?", id);
		assertThat(put(id, "{}").statusCode()).isEqualTo(409);
	}

	@Test
	void sameImageIsReadByOcrOnlyOnce() throws Exception {
		uploadReceipt(receipt(75000));
		uploadAndWait("again.png", png());

		assertThat(ocr.calls()).isEqualTo(1);
	}

	@Test
	void temporaryOcrFailureIsRetriedAndPermanentFailureFailsTheDocument() throws Exception {
		AtomicInteger n = new AtomicInteger();
		ocr.respondWith(() -> {
			if (n.getAndIncrement() == 0) {
				throw new OcrException("바쁨", true);
			}
			return OCR_TEXT;
		});
		assertThat(uploadAndWait("r02.png", sample("receipts/r02.png")).path("status").asString()).isEqualTo("READY");
		assertThat(ocr.calls()).isEqualTo(2);

		ocr.respondWith(() -> {
			throw new OcrException("글자 읽기(OCR) 요청이 거절되었습니다(HTTP 401).", false);
		});
		JsonNode failed = uploadAndWait("r03.png", sample("receipts/r03.png"));
		assertThat(failed.path("status").asString()).isEqualTo("FAILED");
		assertThat(failed.path("failureReason").asString()).contains("401");
		assertThat(failed.has("receiptId")).isFalse();
		assertThat(ocr.calls()).isEqualTo(3);
	}

	@Test
	void mailThatNeedsAReplyGetsADraft() throws Exception {
		llm.respondWith(model(true, "안녕하세요.\n납기 변경 가능 여부는 [확인 필요] 후 말씀드리겠습니다.", receipt(1)));

		JsonNode doc = uploadAndWait("m06.eml", sample("mail/m06.eml"));

		assertThat(doc.path("needsReply").asBoolean()).isTrue();
		assertThat(doc.path("draft").path("body").asString()).contains("[확인 필요]");
		assertThat(doc.path("draft").path("createdAt").asString()).endsWith("+09:00");
		// 메일에는 영수증을 만들지 않는다
		assertThat(doc.has("receiptId")).isFalse();
		assertThat(ocr.calls()).isZero();
	}

	@Test
	void draftHidesSensitiveNumbersButKeepsDatesAndPhoneNumbers() throws Exception {
		llm.respondWith(model(true,
				"계좌 000-000000-00000, 주민 000000-0000000, 카드 0000-0000-0000-0000. 2026-12-21에 010-0000-5678로 연락드리겠습니다.",
				"null"));

		JsonNode doc = uploadAndWait("m07.eml", sample("mail/m07.eml"));
		String body = doc.path("draft").path("body").asString();

		assertThat(body).doesNotContain("000000-0000000").doesNotContain("0000-0000-0000-0000")
			.doesNotContain("000-000000-00000");
		assertThat(body).contains("2026-12-21").contains("010-0000-5678");
		assertThat(fields(doc.path("warnings"))).contains("draft");
	}

	@Test
	void noDraftWhenNoReplyIsNeeded() throws Exception {
		llm.respondWith(model(false, "쓰면 안 되는 초안", "null"));

		JsonNode doc = uploadAndWait("m25.eml", sample("mail/m25.eml"));

		assertThat(doc.path("needsReply").asBoolean()).isFalse();
		assertThat(doc.has("draft")).isFalse();
	}

}
