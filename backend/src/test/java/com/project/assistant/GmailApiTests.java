package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** 단계 6: Gmail 연결과 동기화. */
class GmailApiTests extends ApiTestSupport {

	private static final String MAIL = "From: a@example.com\r\nSubject: hello\r\nMessage-ID: <1@x>\r\n"
			+ "Content-Type: text/plain; charset=UTF-8\r\n\r\n견적 부탁드립니다.\r\n";

	@BeforeEach
	void disconnect() {
		jdbc.update("DELETE FROM gmail_account");
		jdbc.update("DELETE FROM documents WHERE source = 'gmail'");
	}

	private HttpResponse<String> get(String path) throws Exception {
		return send(request(path).GET());
	}

	private HttpResponse<String> sync() throws Exception {
		return send(request("/api/gmail/sync").POST(HttpRequest.BodyPublishers.noBody()));
	}

	private String connect() throws Exception {
		String url = JSON.readTree(get("/api/gmail/connect").body()).path("authUrl").asString();
		String state = url.substring(url.indexOf("state=") + 6);
		HttpResponse<String> callback = get("/api/gmail/callback?code=good-code&state=" + state);
		assertThat(callback.statusCode()).isEqualTo(302);
		assertThat(callback.headers().firstValue("location"))
			.contains("http://localhost:5173/settings?gmail=connected");
		return state;
	}

	@Test
	void syncNeedsAConnection() throws Exception {
		HttpResponse<String> response = sync();

		assertThat(response.statusCode()).isEqualTo(409);
		assertThat(JSON.readTree(response.body()).path("code").asString()).isEqualTo("GMAIL_NOT_CONNECTED");
		assertThat(JSON.readTree(get("/api/gmail/status").body()).path("connected").asBoolean()).isFalse();
	}

	@Test
	void callbackRejectsUnknownReusedOrDeniedState() throws Exception {
		String used = connect();
		jdbc.update("DELETE FROM gmail_account");

		for (String query : new String[] { "code=good-code&state=forged", "code=good-code&state=" + used,
				"error=access_denied", "code=good-code" }) {
			assertThat(get("/api/gmail/callback?" + query).headers().firstValue("location").orElseThrow())
				.endsWith("gmail=failed");
		}
		assertThat(JSON.readTree(get("/api/gmail/status").body()).path("connected").asBoolean()).isFalse();
	}

	@Test
	void importsLabelledMailOnceAndNeverExposesTokens() throws Exception {
		connect();
		gmail.add("m-1", MAIL);

		HttpResponse<String> first = sync();
		HttpResponse<String> second = sync();

		assertThat(first.statusCode()).isEqualTo(202);
		assertThat(JSON.readTree(first.body()).path("fetched").asInt()).isEqualTo(1);
		assertThat(JSON.readTree(second.body()).path("fetched").asInt()).isZero();
		assertThat(JSON.readTree(second.body()).path("skippedDuplicates").asInt()).isEqualTo(1);
		assertThat(gmail.lastQuery()).isEqualTo("label:assistant");
		long id = jdbc.queryForObject("SELECT id FROM documents WHERE external_id = 'm-1'", Long.class);
		JsonNode doc;
		long deadline = System.currentTimeMillis() + 15_000;
		do {
			Thread.sleep(50);
			doc = JSON.readTree(get("/api/documents/" + id).body());
		}
		while (!doc.path("status").asString().equals("READY") && System.currentTimeMillis() < deadline);
		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.path("source").asString()).isEqualTo("gmail");
		assertThat(doc.path("title").asString()).isEqualTo("hello");
		assertThat(doc.has("originalFilename")).isFalse();
		assertThat(get("/api/documents/" + id + "/original").statusCode()).isEqualTo(200);
		String status = get("/api/gmail/status").body();
		assertThat(status).contains("tester@example.com").doesNotContain("secret");
		assertThat(JSON.readTree(status).has("lastSyncAt")).isTrue();
	}

	@Test
	void expiredApprovalDisconnects() throws Exception {
		connect();
		gmail.expire();

		assertThat(sync().statusCode()).isEqualTo(409);

		JsonNode status = JSON.readTree(get("/api/gmail/status").body());
		assertThat(status.path("connected").asBoolean()).isFalse();
		assertThat(status.path("message").asString()).contains("다시 연결");
	}

	/** Gmail에는 읽기만 한다. 쓰기·발송 API 경로나 넓은 권한이 소스에 없어야 한다. */
	@Test
	void gmailCodeIsReadOnly() throws IOException {
		try (Stream<Path> files = Files.walk(Path.of("src", "main", "java", "com", "project", "assistant", "gmail"))) {
			for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
				assertThat(Files.readString(file)).as(file.toString())
					.doesNotContain("/send")
					.doesNotContain("/modify")
					.doesNotContain("/trash")
					.doesNotContain("/drafts")
					.doesNotContain("gmail.compose")
					.doesNotContain("gmail.send")
					.doesNotContain("gmail.modify");
			}
		}
	}

}
