package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 계약의 공통 오류 응답 { code, message, detail }. */
@Import(ErrorResponseTests.FailingController.class)
class ErrorResponseTests extends ApiTestSupport {

	@Test
	void unknownPathUsesContractErrorShape() throws Exception {
		HttpResponse<String> response = send(request("/api/no-such-path"));

		assertThat(response.statusCode()).isEqualTo(404);
		assertThat(response.body())
			.isEqualTo("{\"code\":\"NOT_FOUND\",\"message\":\"요청한 항목을 찾을 수 없습니다.\",\"detail\":{}}");
	}

	@Test
	void unsupportedMethodUsesContractErrorShape() throws Exception {
		HttpResponse<String> response = send(
				request("/api/health").POST(HttpRequest.BodyPublishers.noBody()));

		assertThat(response.statusCode()).isEqualTo(405);
		assertThat(response.headers().firstValue("Allow")).hasValue("GET");
		assertThat(response.body())
			.isEqualTo("{\"code\":\"METHOD_NOT_ALLOWED\",\"message\":\"요청을 처리할 수 없습니다.\",\"detail\":{}}");
	}

	@Test
	void unexpectedErrorDoesNotLeakInternalMessage() throws Exception {
		HttpResponse<String> response = send(request("/test/failure"));

		assertThat(response.statusCode()).isEqualTo(500);
		assertThat(response.body())
			.isEqualTo("{\"code\":\"INTERNAL_SERVER_ERROR\",\"message\":\"서버 오류가 발생했습니다.\",\"detail\":{}}");
	}

	@TestConfiguration(proxyBeanMethods = false)
	@RestController
	static class FailingController {

		@GetMapping("/test/failure")
		String fail() {
			throw new IllegalStateException("internal-only message");
		}

	}

}
