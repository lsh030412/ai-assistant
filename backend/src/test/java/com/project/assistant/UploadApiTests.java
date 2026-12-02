package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 단계 1: 업로드, 목록, 상세, 원본. 입력은 sample-data/의 파일을 그대로 쓴다. */
class UploadApiTests extends ApiTestSupport {

	private static final Path SAMPLES = Path.of("..", "sample-data");

	private static final JsonMapper JSON = JsonMapper.builder().build();

	// ---- 파일 종류별 업로드 (F1-1)

	@Test
	void emlIsStoredAndReadWithHeadersAndBody() throws Exception {
		JsonNode doc = uploadAndWait("m01.eml", sample("mail/m01.eml"));

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.path("source").asString()).isEqualTo("upload");
		assertThat(doc.path("fileType").asString()).isEqualTo("eml");
		assertThat(doc.path("originalFilename").asString()).isEqualTo("m01.eml");
		assertThat(doc.path("title").asString()).isNotBlank().isNotEqualTo("m01.eml");
		assertThat(doc.path("sender").asString()).contains("@");
		assertThat(OffsetDateTime.parse(doc.path("receivedAt").asString())).isNotNull();
		assertThat(doc.path("rawText").asString()).contains("보낸 사람:", "제목:", "날짜:");
		assertThat(doc.path("rawText").asString()).doesNotContain(String.valueOf((char) 13));
		assertThat(doc.path("hasOriginal").asBoolean()).isTrue();
	}

	@Test
	void quotedPrintableMailIsDecoded() throws Exception {
		JsonNode doc = uploadAndWait("m10.eml", sample("mail/m10.eml"));

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.path("title").asString()).isEqualTo("11월 인쇄물 거래명세서");
		assertThat(doc.path("rawText").asString()).contains("안녕하세요", "180,000원");
	}

	@Test
	void htmlMailBodyIsReadAsText() throws Exception {
		JsonNode doc = uploadAndWait("m23.eml", sample("mail/m23.eml"));

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.path("rawText").asString()).isNotBlank().doesNotContain("<html", "<div", "</p>");
	}

	@Test
	void everySampleMailCanBeRead() throws Exception {
		try (var files = Files.list(SAMPLES.resolve("mail"))) {
			for (Path file : files.filter(p -> p.toString().endsWith(".eml")).sorted().toList()) {
				JsonNode doc = uploadAndWait(file.getFileName().toString(), Files.readAllBytes(file));
				assertThat(doc.path("status").asString()).as(file.getFileName().toString()).isEqualTo("READY");
				assertThat(doc.path("rawText").asString()).as(file.getFileName().toString()).isNotBlank();
				assertThat(doc.path("receivedAt").asString()).as(file.getFileName().toString()).isNotBlank();
			}
		}
	}

	@Test
	void kakaoTxtIsReadAsKakaoSourceWithRoomAndLastMessageTime() throws Exception {
		JsonNode doc = uploadAndWait("k01_hanbit.txt", sample("kakao/k01_hanbit.txt"));

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.path("source").asString()).isEqualTo("kakao_txt");
		assertThat(doc.path("fileType").asString()).isEqualTo("kakao_txt");
		assertThat(doc.path("title").asString()).isEqualTo("k01_hanbit.txt");
		assertThat(doc.path("sender").asString()).isEqualTo("정한빛 한빛카페");
		OffsetDateTime received = OffsetDateTime.parse(doc.path("receivedAt").asString());
		assertThat(received.toLocalDate()).isAfter(java.time.LocalDate.of(2026, 11, 26));
		assertThat(doc.path("rawText").asString()).contains("라벨 주문 메일");
	}

	@Test
	void everySampleKakaoChatCanBeRead() throws Exception {
		try (var files = Files.list(SAMPLES.resolve("kakao"))) {
			for (Path file : files.filter(p -> p.toString().endsWith(".txt")).sorted().toList()) {
				JsonNode doc = uploadAndWait(file.getFileName().toString(), Files.readAllBytes(file));
				assertThat(doc.path("status").asString()).as(file.getFileName().toString()).isEqualTo("READY");
				assertThat(doc.path("receivedAt").asString()).as(file.getFileName().toString()).isNotBlank();
			}
		}
	}

	@Test
	void csvWithBomIsReadAsUtf8() throws Exception {
		JsonNode doc = uploadAndWait("ledger_2026-11.csv", sample("ledger/ledger_2026-11.csv"));

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.path("fileType").asString()).isEqualTo("csv");
		assertThat(doc.path("rawText").asString()).startsWith("날짜,거래처").contains("한빛카페");
	}

	@Test
	void csvInCp949IsReadToo() throws Exception {
		byte[] cp949 = "날짜,거래처\n2026-11-03,한빛카페\n".getBytes(Charset.forName("x-windows-949"));

		JsonNode doc = uploadAndWait("cp949.csv", cp949);

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.path("rawText").asString()).contains("날짜,거래처", "한빛카페");
	}

	@Test
	void pdfTextLayerIsRead() throws Exception {
		JsonNode doc = uploadAndWait("receipt.pdf", pdf("Receipt 12345"));

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.path("fileType").asString()).isEqualTo("pdf");
		assertThat(doc.path("rawText").asString()).contains("Receipt 12345");
	}

	@Test
	void pdfWithoutTextLayerIsReadyWithNoRawText() throws Exception {
		JsonNode doc = uploadAndWait("scan.pdf", pdf(null));

		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.has("rawText")).isFalse();
	}

	@Test
	void imagesAreStoredWithoutRawText() throws Exception {
		for (String name : new String[] { "receipt.png", "receipt.jpg", "receipt.JPEG" }) {
			String format = name.toLowerCase().endsWith("png") ? "png" : "jpg";
			JsonNode doc = uploadAndWait(name, image(format));

			assertThat(doc.path("status").asString()).as(name).isEqualTo("READY");
			assertThat(doc.path("fileType").asString()).as(name).isEqualTo("image");
			assertThat(doc.has("rawText")).as(name).isFalse();
			assertThat(doc.path("hasOriginal").asBoolean()).as(name).isTrue();
		}
	}

	// ---- 읽기 실패는 FAILED와 사유

	@Test
	void textFileThatIsNotAKakaoExportFailsWithReason() throws Exception {
		JsonNode doc = uploadAndWait("memo.txt", "그냥 메모입니다.\n두 번째 줄".getBytes(StandardCharsets.UTF_8));

		assertThat(doc.path("status").asString()).isEqualTo("FAILED");
		assertThat(doc.path("failureReason").asString()).contains("카카오톡");
	}

	@Test
	void brokenPdfFailsWithReason() throws Exception {
		JsonNode doc = uploadAndWait("broken.pdf", "not a pdf".getBytes(StandardCharsets.UTF_8));

		assertThat(doc.path("status").asString()).isEqualTo("FAILED");
		assertThat(doc.path("failureReason").asString()).isNotBlank();
	}

	@Test
	void imageThatIsNotAnImageFailsWithReason() throws Exception {
		JsonNode doc = uploadAndWait("fake.png", "text".getBytes(StandardCharsets.UTF_8));

		assertThat(doc.path("status").asString()).isEqualTo("FAILED");
		assertThat(doc.path("failureReason").asString()).isNotBlank();
	}

	@Test
	void failedDocumentHasNoClassification() throws Exception {
		JsonNode doc = uploadAndWait("broken2.pdf", "x".getBytes(StandardCharsets.UTF_8));

		assertThat(doc.has("category")).isFalse();
		assertThat(doc.has("summary")).isFalse();
		assertThat(doc.has("confidence")).isFalse();
	}

	// ---- 접수 응답과 상태

	@Test
	void uploadIsAcceptedImmediatelyAsUploaded() throws Exception {
		HttpResponse<String> response = upload("m02.eml", sample("mail/m02.eml"));

		assertThat(response.statusCode()).isEqualTo(202);
		JsonNode body = JSON.readTree(response.body());
		assertThat(body.path("status").asString()).isEqualTo("UPLOADED");
		assertThat(body.path("documentId").asLong()).isPositive();
		assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
	}

	@Test
	void sameFileUploadedTwiceMakesTwoDocuments() throws Exception {
		long first = JSON.readTree(upload("m03.eml", sample("mail/m03.eml")).body()).path("documentId").asLong();
		long second = JSON.readTree(upload("m03.eml", sample("mail/m03.eml")).body()).path("documentId").asLong();

		assertThat(second).isNotEqualTo(first);
	}

	@Test
	void detailHasEmptyExtractionArraysInStageOne() throws Exception {
		JsonNode doc = uploadAndWait("m04.eml", sample("mail/m04.eml"));

		assertThat(doc.path("tasks").isArray()).isTrue();
		assertThat(doc.path("tasks")).isEmpty();
		assertThat(doc.path("events")).isEmpty();
		assertThat(doc.path("entities")).isEmpty();
		assertThat(doc.has("processedBy")).isFalse();
	}

	// ---- 거절 (계약의 오류 코드)

	@Test
	void unsupportedExtensionIs415() throws Exception {
		HttpResponse<String> response = upload("virus.exe", new byte[] { 1, 2, 3 });

		assertThat(response.statusCode()).isEqualTo(415);
		assertError(response, "UNSUPPORTED_TYPE");
	}

	@Test
	void fileWithoutExtensionIs415() throws Exception {
		assertThat(upload("README", new byte[] { 1 }).statusCode()).isEqualTo(415);
	}

	@Test
	void emptyFileIs400() throws Exception {
		HttpResponse<String> response = upload("empty.csv", new byte[0]);

		assertThat(response.statusCode()).isEqualTo(400);
		assertError(response, "EMPTY_FILE");
	}

	@Test
	void missingFilePartIs400() throws Exception {
		HttpResponse<String> response = send(request("/api/uploads")
			.header("Content-Type", "multipart/form-data; boundary=xx")
			.POST(HttpRequest.BodyPublishers.ofString("--xx\r\nContent-Disposition: form-data; name=\"other\"\r\n\r\nv\r\n--xx--\r\n")));

		assertThat(response.statusCode()).isEqualTo(400);
		assertError(response, "EMPTY_FILE");
	}

	@Test
	void fileOverTenMegabytesIs413() throws Exception {
		HttpResponse<String> response = upload("big.csv", new byte[10 * 1024 * 1024 + 1]);

		assertThat(response.statusCode()).isEqualTo(413);
		assertError(response, "FILE_TOO_LARGE");
	}

	@Test
	void fileOfExactlyTenMegabytesIsAccepted() throws Exception {
		byte[] content = new byte[10 * 1024 * 1024];
		java.util.Arrays.fill(content, (byte) 'a');

		assertThat(upload("limit.csv", content).statusCode()).isEqualTo(202);
	}

	// ---- 목록

	@Test
	void listIsNewestFirstAndTotalCountsAll() throws Exception {
		long before = list("").path("total").asLong();
		long a = id(upload("order-a.csv", "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8)));
		long b = id(upload("order-b.csv", "a,b\n3,4\n".getBytes(StandardCharsets.UTF_8)));

		JsonNode page = list("?size=2");

		assertThat(page.path("total").asLong()).isEqualTo(before + 2);
		assertThat(page.path("items")).hasSize(2);
		assertThat(page.path("items").get(0).path("id").asLong()).isEqualTo(b);
		assertThat(page.path("items").get(1).path("id").asLong()).isEqualTo(a);
		JsonNode item = page.path("items").get(0);
		assertThat(item.path("title").asString()).isEqualTo("order-b.csv");
		assertThat(OffsetDateTime.parse(item.path("createdAt").asString())).isNotNull();
		assertThat(item.has("rawText")).isFalse();
	}

	@Test
	void listPagesAndFiltersByStatus() throws Exception {
		uploadAndWait("filter-ok.csv", "a\n1\n".getBytes(StandardCharsets.UTF_8));
		uploadAndWait("filter-bad.pdf", "bad".getBytes(StandardCharsets.UTF_8));

		JsonNode failed = list("?status=FAILED&size=100");
		assertThat(failed.path("total").asLong()).isPositive();
		for (JsonNode item : failed.path("items")) {
			assertThat(item.path("status").asString()).isEqualTo("FAILED");
		}
		JsonNode second = list("?size=1&page=1");
		assertThat(second.path("items")).hasSize(1);
		assertThat(second.path("total").asLong()).isGreaterThan(1);
	}

	@Test
	void listRejectsBadParameters() throws Exception {
		for (String query : new String[] { "?size=0", "?size=101", "?page=-1", "?status=DONE", "?category=없는분류",
				"?size=abc" }) {
			HttpResponse<String> response = send(request("/api/documents" + query).GET());
			assertThat(response.statusCode()).as(query).isEqualTo(400);
			assertThat(JSON.readTree(response.body()).path("code").asString()).as(query).isNotBlank();
		}
	}

	@Test
	void listAcceptsCategoryFilterEvenWhenNothingIsClassifiedYet() throws Exception {
		JsonNode result = list("?category=" + java.net.URLEncoder.encode("견적/주문", StandardCharsets.UTF_8));

		assertThat(result.path("items")).isEmpty();
		assertThat(result.path("total").asLong()).isZero();
	}

	// ---- 상세와 원본

	@Test
	void unknownDocumentIs404() throws Exception {
		for (String path : new String[] { "/api/documents/999999999", "/api/documents/999999999/original" }) {
			HttpResponse<String> response = send(request(path).GET());
			assertThat(response.statusCode()).as(path).isEqualTo(404);
			assertThat(JSON.readTree(response.body()).path("code").asString()).as(path).isEqualTo("NOT_FOUND");
		}
	}

	@Test
	void originalIsReturnedByteForByte() throws Exception {
		byte[] png = image("png");
		long id = id(upload("original.png", png));

		HttpResponse<byte[]> response = sendBytes(request("/api/documents/" + id + "/original").GET());

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/octet-stream");
		assertThat(response.body()).isEqualTo(png);
	}

	@Test
	void pathInFilenameIsReducedToTheName() throws Exception {
		JsonNode doc = uploadAndWait("C:\\Users\\someone\\Desktop\\paths.csv", "a\n1\n".getBytes(StandardCharsets.UTF_8));

		assertThat(doc.path("originalFilename").asString()).isEqualTo("paths.csv");
	}

	// ---- 도구

	private static byte[] sample(String relative) throws IOException {
		return Files.readAllBytes(SAMPLES.resolve(relative));
	}

	private static long id(HttpResponse<String> uploadResponse) {
		assertThat(uploadResponse.statusCode()).isEqualTo(202);
		return JSON.readTree(uploadResponse.body()).path("documentId").asLong();
	}

	private JsonNode list(String query) throws Exception {
		HttpResponse<String> response = send(request("/api/documents" + query).GET());
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private void assertError(HttpResponse<String> response, String code) {
		JsonNode error = JSON.readTree(response.body());
		assertThat(error.path("code").asString()).isEqualTo(code);
		assertThat(error.path("message").asString()).isNotBlank();
	}

	/** 올리고, READY 또는 FAILED가 될 때까지 기다린 뒤 상세를 돌려준다. */
	private JsonNode uploadAndWait(String filename, byte[] content) throws Exception {
		long id = id(upload(filename, content));
		long deadline = System.currentTimeMillis() + 15_000;
		JsonNode doc;
		do {
			HttpResponse<String> response = send(request("/api/documents/" + id).GET());
			assertThat(response.statusCode()).isEqualTo(200);
			doc = JSON.readTree(response.body());
			String status = doc.path("status").asString();
			if (status.equals("READY") || status.equals("FAILED")) {
				return doc;
			}
			Thread.sleep(50);
		}
		while (System.currentTimeMillis() < deadline);
		throw new AssertionError("15초 안에 처리가 끝나지 않았습니다: " + doc);
	}

	private HttpResponse<String> upload(String filename, byte[] content) throws Exception {
		String boundary = "----test" + UUID.randomUUID();
		ByteArrayOutputStream body = new ByteArrayOutputStream(content.length + 256);
		body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
				+ "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		body.write(content);
		body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return send(request("/api/uploads").header("Content-Type", "multipart/form-data; boundary=" + boundary)
			.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())));
	}

	private static byte[] pdf(String text) throws IOException {
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			PDPage page = new PDPage();
			document.addPage(page);
			if (text != null) {
				try (PDPageContentStream content = new PDPageContentStream(document, page)) {
					content.beginText();
					content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
					content.newLineAtOffset(72, 700);
					content.showText(text);
					content.endText();
				}
			}
			document.save(out);
			return out.toByteArray();
		}
	}

	private static byte[] image(String format) throws IOException {
		BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(img, format, out);
		return out.toByteArray();
	}

}
