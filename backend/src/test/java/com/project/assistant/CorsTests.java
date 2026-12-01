package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CorsTests extends ApiTestSupport {

	private static final String DEV_SERVER = "http://localhost:5173";

	@Test
	void devServerCanCallApi() throws Exception {
		HttpResponse<String> response = send(request("/api/health").header("Origin", DEV_SERVER));

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).hasValue(DEV_SERVER);
	}

	@ParameterizedTest
	@ValueSource(strings = { "GET", "POST", "PUT", "DELETE" })
	void devServerPreflightAllowsContractMethods(String method) throws Exception {
		HttpResponse<String> response = send(preflight(DEV_SERVER, method));

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).hasValue(DEV_SERVER);
		assertThat(response.headers().firstValue("Access-Control-Allow-Methods").orElse("")).contains(method);
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://localhost:3000", "http://127.0.0.1:5173", "https://example.com" })
	void otherOriginsAreRejected(String origin) throws Exception {
		HttpResponse<String> response = send(preflight(origin, "GET"));

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
	}

	private HttpRequest.Builder preflight(String origin, String method) {
		return request("/api/health")
			.method("OPTIONS", HttpRequest.BodyPublishers.noBody())
			.header("Origin", origin)
			.header("Access-Control-Request-Method", method);
	}

}
