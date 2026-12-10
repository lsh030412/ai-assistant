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
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** 네이버 CLOVA OCR(General) 구현. 키와 주소는 환경 변수(OCR_API_KEY, OCR_INVOKE_URL)로만 받는다. */
@Component
@ConditionalOnProperty(name = "app.ocr.provider", havingValue = "clova")
public class ClovaOcrGateway implements OcrGateway {

	private final JsonMapper json;

	private final String apiKey;

	private final String invokeUrl;

	private final Duration timeout;

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

	public ClovaOcrGateway(JsonMapper json, @Value("${app.ocr.api-key}") String apiKey,
			@Value("${app.ocr.invoke-url}") String invokeUrl, @Value("${app.ocr.timeout-seconds}") long timeoutSeconds) {
		this.json = json;
		this.apiKey = apiKey.strip();
		this.invokeUrl = invokeUrl.strip();
		this.timeout = Duration.ofSeconds(timeoutSeconds);
	}

	@Override
	public String read(byte[] image, String format) throws OcrException {
		if (apiKey.isEmpty() || !invokeUrl.startsWith("https://")) {
			throw new OcrException("글자 읽기(OCR) 설정이 없습니다. OCR_API_KEY와 OCR_INVOKE_URL을 환경 변수로 설정하세요.", false);
		}
		ObjectNode body = json.createObjectNode();
		body.put("version", "V2");
		body.put("requestId", UUID.randomUUID().toString());
		body.put("timestamp", System.currentTimeMillis());
		body.put("lang", "ko");
		body.putArray("images")
			.addObject()
			.put("format", format)
			.put("name", "document")
			.put("data", Base64.getEncoder().encodeToString(image));
		HttpResponse<String> response;
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(invokeUrl))
				.timeout(timeout)
				.header("Content-Type", "application/json")
				.header("X-OCR-SECRET", apiKey)
				.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
				.build();
			response = client.send(request, HttpResponse.BodyHandlers.ofString());
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new OcrException("글자 읽기(OCR) 호출이 중단되었습니다.", false, ex);
		}
		catch (IOException ex) {
			throw new OcrException("글자 읽기(OCR) 서비스에 연결하지 못했습니다.", true, ex);
		}
		catch (IllegalArgumentException ex) {
			// 예외 메시지에 주소나 키가 들어 있을 수 있어 넘기지 않는다.
			throw new OcrException("글자 읽기(OCR) 설정 값의 형식이 올바르지 않습니다.", false);
		}
		int status = response.statusCode();
		if (status == 429 || status >= 500) {
			throw new OcrException("글자 읽기(OCR) 서비스가 바쁘거나 한도를 넘었습니다(HTTP " + status + ").", true);
		}
		if (status != 200) {
			throw new OcrException("글자 읽기(OCR) 요청이 거절되었습니다(HTTP " + status + ").", false);
		}
		return parse(response.body());
	}

	String parse(String responseBody) throws OcrException {
		JsonNode image;
		try {
			image = json.readTree(responseBody).path("images").path(0);
		}
		catch (JacksonException ex) {
			throw new OcrException("글자 읽기(OCR) 응답을 읽지 못했습니다.", true, ex);
		}
		if (!"SUCCESS".equals(image.path("inferResult").asString(""))) {
			throw new OcrException("글자 읽기(OCR)에 실패했습니다.", false);
		}
		List<LineAssembler.Piece> pieces = new ArrayList<>();
		for (JsonNode field : image.path("fields")) {
			String text = field.path("inferText").asString("");
			JsonNode v = field.path("boundingPoly").path("vertices");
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
