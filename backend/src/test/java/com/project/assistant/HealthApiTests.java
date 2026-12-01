package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

class HealthApiTests extends ApiTestSupport {

	@Test
	void healthReturnsStatusUp() throws Exception {
		HttpResponse<String> response = send(request("/api/health"));

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.headers().firstValue("Content-Type")).hasValue("application/json");
		assertThat(response.body()).isEqualTo("{\"status\":\"UP\"}");
	}

}
