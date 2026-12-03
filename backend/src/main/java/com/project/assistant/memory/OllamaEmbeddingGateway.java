package com.project.assistant.memory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** 이 컴퓨터의 Ollama(/api/embed)를 부른다. */
@Component
public class OllamaEmbeddingGateway implements EmbeddingGateway {

	private static final String DEFAULT_BASE_URL = "http://localhost:11434";

	private final JsonMapper json;

	private final URI endpoint;

	private final String model;

	private final String keepAlive;

	private final Duration timeout;

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

	public OllamaEmbeddingGateway(JsonMapper json, @Value("${app.embedding.base-url}") String baseUrl,
			@Value("${app.embedding.model}") String model, @Value("${app.embedding.keep-alive}") String keepAlive,
			@Value("${app.embedding.timeout-seconds}") long timeoutSeconds) {
		this.json = json;
		String base = baseUrl.isBlank() ? DEFAULT_BASE_URL : baseUrl.strip().replaceAll("/+$", "");
		this.endpoint = URI.create(base + "/api/embed");
		this.model = model;
		this.keepAlive = keepAlive;
		this.timeout = Duration.ofSeconds(timeoutSeconds);
	}

	@Override
	public String model() {
		return model;
	}

	@Override
	public List<float[]> embed(List<String> texts) throws EmbeddingException {
		ObjectNode body = json.createObjectNode();
		body.put("model", model);
		body.put("keep_alive", keepAlive);
		ArrayNode input = body.putArray("input");
		texts.forEach(input::add);
		HttpRequest request = HttpRequest.newBuilder(endpoint)
			.timeout(timeout)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
			.build();
		try {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				throw new EmbeddingException("임베딩 모델 호출 실패(HTTP " + response.statusCode() + "). 모델 " + model + "이 설치돼 있는지 확인하세요.");
			}
			JsonNode embeddings = json.readTree(response.body()).path("embeddings");
			if (embeddings.size() != texts.size()) {
				throw new EmbeddingException("임베딩 응답의 개수가 맞지 않습니다.");
			}
			List<float[]> vectors = new ArrayList<>();
			for (JsonNode row : embeddings) {
				if (row.size() != DIMENSIONS) {
					throw new EmbeddingException("임베딩 차원이 " + DIMENSIONS + "이 아닙니다.");
				}
				float[] vector = new float[DIMENSIONS];
				for (int i = 0; i < DIMENSIONS; i++) {
					vector[i] = (float) row.get(i).asDouble();
				}
				vectors.add(vector);
			}
			return vectors;
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new EmbeddingException("임베딩 호출이 중단되었습니다.", ex);
		}
		catch (IOException | JacksonException ex) {
			throw new EmbeddingException("로컬 임베딩 모델(Ollama)에 연결하지 못했습니다.", ex);
		}
	}

}
