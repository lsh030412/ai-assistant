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

/** Ollama의 채팅 API 구현. */
@Component
public class OllamaLlmGateway implements LocalLlmGateway {

	private static final String DEFAULT_BASE_URL = "http://localhost:11434";

	private static final String DOWN = "로컬 모델(Ollama)에 연결하지 못했습니다. 민감한 자료는 외부 모델로 대신 보내지 않습니다.";

	private final JsonMapper json;

	private final String baseUrl;

	private final String model;

	private final String keepAlive;

	private final Duration timeout;

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

	public OllamaLlmGateway(JsonMapper json, @Value("${app.local-llm.base-url}") String baseUrl,
			@Value("${app.local-llm.model}") String model, @Value("${app.local-llm.keep-alive}") String keepAlive,
			@Value("${app.local-llm.timeout-seconds}") long timeoutSeconds) {
		this.json = json;
		this.baseUrl = baseUrl.isBlank() ? DEFAULT_BASE_URL : baseUrl.strip().replaceAll("/+$", "");
		this.model = model;
		this.keepAlive = keepAlive;
		this.timeout = Duration.ofSeconds(timeoutSeconds);
	}

	@Override
	public String model() {
		return model;
	}

	@Override
	public boolean available() {
		HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/tags"))
			.timeout(Duration.ofSeconds(2))
			.build();
		try {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				return false;
			}
			for (JsonNode installed : json.readTree(response.body()).path("models")) {
				String name = installed.path("name").asString("");
				if (name.equals(model) || name.equals(model + ":latest")) {
					return true;
				}
			}
			return false;
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return false;
		}
		catch (IOException | JacksonException ex) {
			return false;
		}
	}

	@Override
	public String complete(String system, String user) throws LlmException {
		return complete(system, user, null);
	}

	@Override
	public String complete(String system, String user, String schema) throws LlmException {
		ObjectNode body = json.createObjectNode();
		body.put("model", model);
		body.put("stream", false);
		if (schema == null) {
			body.put("format", "json");
		}
		else {
			body.set("format", json.readTree(schema));
		}
		// 생각 과정을 먼저 쓰는 모델은 끈다(느리고 JSON을 못 채운다).
		body.put("think", false);
		body.put("keep_alive", keepAlive);
		ObjectNode options = body.putObject("options");
		options.put("temperature", 0);
		options.put("num_ctx", 8192);
		options.put("num_predict", 2048);
		var messages = body.putArray("messages");
		messages.addObject().put("role", "system").put("content", system);
		messages.addObject().put("role", "user").put("content", user);

		HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/chat"))
			.timeout(timeout)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
			.build();
		try {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				throw new LlmException("로컬 모델 호출 실패(HTTP " + response.statusCode() + "). 모델 " + model
						+ "이 설치돼 있는지 확인하세요.", false);
			}
			JsonNode content = json.readTree(response.body()).path("message").path("content");
			if (!content.isString() || content.asString().isBlank()) {
				throw new LlmException("로컬 모델 응답에 내용이 없습니다.", true);
			}
			return content.asString();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new LlmException("로컬 모델 호출이 중단되었습니다.", false, ex);
		}
		catch (IOException | JacksonException ex) {
			throw new LlmException(DOWN, false, ex);
		}
	}

}
