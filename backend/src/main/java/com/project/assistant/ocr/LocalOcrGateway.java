package com.project.assistant.ocr;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 자체 로컬 비전 OCR 서버(vision-ocr: OpenCV 전처리 + PaddleOCR) 구현.
 * app.ocr.provider=local 일 때 활성화되며, 외부 클라우드로 이미지를 보내지 않는다.
 */
@Component
@ConditionalOnProperty(name = "app.ocr.provider", havingValue = "local", matchIfMissing = true)
public class LocalOcrGateway implements OcrGateway {

	private final JsonMapper json;

	private final String baseUrl;

	private final Duration timeout;

	private final HttpClient client = HttpClient.newBuilder()
		.version(HttpClient.Version.HTTP_1_1)
		.connectTimeout(Duration.ofSeconds(10))
		.build();

	public LocalOcrGateway(JsonMapper json,
			@Value("${app.ocr.local-url:http://127.0.0.1:18090}") String baseUrl,
			@Value("${app.ocr.timeout-seconds:60}") long timeoutSeconds) {
		this.json = json;
		String stripped = baseUrl.strip();
		this.baseUrl = stripped.endsWith("/") ? stripped.substring(0, stripped.length() - 1) : stripped;
		this.timeout = Duration.ofSeconds(timeoutSeconds);
	}

	@Override
	public String read(byte[] image, String format) throws OcrException {
		if (baseUrl.isEmpty()) {
			throw new OcrException("로컬 비전 OCR 주소(OCR_LOCAL_URL)가 비어 있습니다.", false);
		}
		ObjectNode body = json.createObjectNode();
		body.put("format", (format == null || format.isBlank()) ? "jpg" : format);
		body.put("data", Base64.getEncoder().encodeToString(image));

		HttpResponse<String> response;
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/ocr"))
				.timeout(timeout)
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
				.build();
			response = client.send(request, HttpResponse.BodyHandlers.ofString());
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new OcrException("로컬 비전 OCR 호출이 중단되었습니다.", false, ex);
		}
		catch (IOException ex) {
			throw new OcrException("로컬 비전 OCR 서버(" + baseUrl + ")에 연결하지 못했습니다. vision-ocr 컨테이너가 실행 중인지 확인하세요.", true, ex);
		}
		catch (IllegalArgumentException ex) {
			throw new OcrException("로컬 비전 OCR 주소 형식이 올바르지 않습니다.", false);
		}

		int status = response.statusCode();
		if (status == 503 || status >= 500) {
			throw new OcrException("로컬 비전 OCR 서버가 준비 중이거나 오류가 발생했습니다(HTTP " + status + ").", true);
		}
		if (status != 200) {
			throw new OcrException("로컬 비전 OCR 요청이 거절되었습니다(HTTP " + status + ").", false);
		}
		return parse(response.body());
	}

	String parse(String responseBody) throws OcrException {
		JsonNode root;
		try {
			root = json.readTree(responseBody);
		}
		catch (JacksonException ex) {
			throw new OcrException("로컬 비전 OCR 응답을 읽지 못했습니다.", true, ex);
		}
		List<LineAssembler.Piece> pieces = new ArrayList<>();
		for (JsonNode field : root.path("fields")) {
			String text = field.path("text").asString("");
			JsonNode v = field.path("vertices");
			if (text.isBlank() || v.size() < 4) {
				continue;
			}
			double leftX = v.get(0).path("x").asDouble();
			double leftY = v.get(0).path("y").asDouble();
			pieces.add(new LineAssembler.Piece(text, leftX, leftY, v.get(1).path("x").asDouble(),
					v.get(1).path("y").asDouble(),
					Math.hypot(v.get(3).path("x").asDouble() - leftX, v.get(3).path("y").asDouble() - leftY)));
		}
		return LineAssembler.assemble(pieces);
	}

}
