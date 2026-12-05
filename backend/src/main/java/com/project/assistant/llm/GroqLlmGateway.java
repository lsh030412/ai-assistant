package com.project.assistant.llm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Groq의 OpenAI 호환 채팅 API 구현. 키와 모델은 환경 변수(CLOUD_LLM_API_KEY, CLOUD_LLM_MODEL)로만 받는다. */
@Component
public class GroqLlmGateway implements LlmGateway {

	private final JsonMapper json;

	private final String baseUrl;

	private final String apiKey;

	private final String model;

	private final Duration timeout;

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

	public GroqLlmGateway(JsonMapper json, @Value("${app.llm.base-url}") String baseUrl,
			@Value("${app.llm.api-key}") String apiKey, @Value("${app.llm.model}") String model,
			@Value("${app.llm.timeout-seconds}") long timeoutSeconds) {
		this.json = json;
		this.baseUrl = baseUrl.replaceAll("/+$", "");
		this.apiKey = apiKey;
		this.model = model;
		this.timeout = Duration.ofSeconds(timeoutSeconds);
	}

	@Override
	public String model() {
		return model;
	}

	@Override
	public String location() {
		return "cloud";
	}

	@Override
	public String complete(String system, String user) throws LlmException {
		return complete(model, system, user);
	}

	@Override
	public String complete(String model, String system, String user) throws LlmException {
		if (apiKey.isBlank() || model.isBlank()) {
			throw new LlmException("클라우드 LLM 설정이 없습니다. CLOUD_LLM_API_KEY와 CLOUD_LLM_MODEL을 환경 변수로 설정하세요.", false);
		}
		ObjectNode body = json.createObjectNode();
		body.put("model", model);
		body.put("temperature", 0);
		body.put("max_tokens", 4096);
		body.putObject("response_format").put("type", "json_object");
		var messages = body.putArray("messages");
		messages.addObject().put("role", "system").put("content", system);
		messages.addObject().put("role", "user").put("content", user);

		HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
			.timeout(timeout)
			.header("Content-Type", "application/json")
			.header("Authorization", "Bearer " + apiKey)
			.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
			.build();
		HttpResponse<String> response;
		try {
			response = client.send(request, HttpResponse.BodyHandlers.ofString());
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new LlmException("클라우드 LLM 호출이 중단되었습니다.", false, ex);
		}
		catch (IOException ex) {
			// 연결 실패·시간 초과. 예외 메시지에는 주소만 있고 키는 없다.
			throw new LlmException("클라우드 LLM에 연결하지 못했습니다(시간 초과 또는 네트워크 오류).", true, ex);
		}
		int status = response.statusCode();
		if (status == 429) {
			throw LlmException.rateLimited("클라우드 LLM 호출 한도를 넘었습니다(HTTP 429).");
		}
		if (status >= 500) {
			throw new LlmException("클라우드 LLM 서버가 바쁘거나 오류 상태입니다(HTTP " + status + ").", true);
		}
		if (status != 200) {
			// 응답 본문은 사용자에게 보이는 사유에 넣지 않는다.
			throw new LlmException("클라우드 LLM이 요청을 받아들이지 않았습니다(HTTP " + status + ").", false);
		}
		try {
			JsonNode content = json.readTree(response.body()).path("choices").path(0).path("message").path("content");
			if (!content.isString() || content.asString().isBlank()) {
				throw new LlmException("클라우드 LLM 응답에 내용이 없습니다.", true);
			}
			return content.asString();
		}
		catch (JacksonException ex) {
			throw new LlmException("클라우드 LLM 응답을 읽지 못했습니다.", true, ex);
		}
	}

}
