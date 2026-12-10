package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 실제 서버를 임의 포트로 띄우고 HTTP로 호출한다. 업로드 원본은 임시 폴더에 저장한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "app.llm.min-interval-ms=0", "app.llm.retry-backoff-ms=5", "app.ocr.retry-backoff-ms=5", "app.llm.max-attempts=3",
				"app.understanding.cross-check=false", "app.gmail.poll-minutes=0", "app.alerts.scan-minutes=0",
				"app.slack.input-channels=CINPUT", "app.slack.notify-channel=CNOTIFY", "app.slack.socket-enabled=false",
				// 기존 테스트는 로그인 없이, 클라우드를 켠 상태로 본다. 메신저 버전의 기본값은 MessengerApiTests가 본다.
				"app.auth.required=false", "app.llm.cloud-enabled=true", "app.chat.analyze-idle-seconds=0" })
@Import(FakeLlmConfig.class)
abstract class ApiTestSupport {

	private static final Path UPLOAD_DIR = createUploadDir();

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Autowired
	FakeLlmGateway llm;

	@Autowired
	FakeOcrGateway ocr;

	@Autowired
	FakeLocalLlmGateway localLlm;

	@Autowired
	FakeEmbeddingGateway embeddings;

	@Autowired
	FakeGmailGateway gmail;

	@Autowired
	FakeCalendarGateway calendar;

	@Autowired
	JdbcTemplate jdbc;

	/** 테스트마다 가짜 모델을 처음 상태로 돌리고, 이전 테스트가 남긴 응답 캐시를 지운다(캐시 때문에 응답이 섞이지 않게). */
	@BeforeEach
	void resetFakeModel() {
		llm.reset();
		localLlm.reset();
		// 기존 테스트는 샘플을 모두 가짜 클라우드로 보낸다. 선택 규칙은 ModelRoutingApiTests가 본다.
		jdbc.update("UPDATE model_settings SET mode = 'cloud'");
		jdbc.update("DELETE FROM llm_cache");
		ocr.reset();
		embeddings.reset();
		gmail.reset();
		calendar.reset();
		jdbc.update("DELETE FROM ocr_cache");
	}

	private static Path createUploadDir() {
		try {
			return Files.createTempDirectory("assistant-test-uploads");
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	@DynamicPropertySource
	static void uploadDir(DynamicPropertyRegistry registry) {
		registry.add("app.upload-dir", UPLOAD_DIR::toString);
	}

	HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
	}

	HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
		return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	HttpResponse<byte[]> sendBytes(HttpRequest.Builder request) throws IOException, InterruptedException {
		return client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
	}


	static final Path SAMPLES = Path.of("..", "sample-data");

	static final JsonMapper JSON = JsonMapper.builder().build();

	static byte[] sample(String relative) throws IOException {
		return Files.readAllBytes(SAMPLES.resolve(relative));
	}

	static long id(HttpResponse<String> uploadResponse) {
		assertThat(uploadResponse.statusCode()).isEqualTo(202);
		return JSON.readTree(uploadResponse.body()).path("documentId").asLong();
	}

	/** 올리고, READY 또는 FAILED가 될 때까지 기다린 뒤 상세를 돌려준다. */
	JsonNode uploadAndWait(String filename, byte[] content) throws Exception {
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

	HttpResponse<String> upload(String filename, byte[] content) throws Exception {
		String boundary = "----test" + UUID.randomUUID();
		ByteArrayOutputStream body = new ByteArrayOutputStream(content.length + 256);
		body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
				+ "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		body.write(content);
		body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return send(request("/api/uploads").header("Content-Type", "multipart/form-data; boundary=" + boundary)
			.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())));
	}

}
