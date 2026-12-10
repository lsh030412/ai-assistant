package com.project.assistant.gmail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/** 실제 통신 코드를 로컬 가짜 서버에 붙여 확인한다. 구글에는 접속하지 않는다. */
class GoogleGmailGatewayTests {

	private static final String SCOPE = "https://www.googleapis.com/auth/gmail.readonly";

	/** "-"와 "_"가 나오는 바이트가 있어야 URL용 base64 해독을 확인할 수 있다. */
	private static final String MAIL = "Subject: 견적 문의 ?>~\r\n\r\n안녕하세요??>>~~\r\n";

	private final List<String> requests = new ArrayList<>();

	private HttpServer server;

	private GoogleGmailGateway gateway;

	private int tokenStatus = 200;

	private String tokenBody = "{\"access_token\":\"a\",\"refresh_token\":\"r\",\"scope\":\"" + SCOPE + "\"}";

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			String uri = exchange.getRequestURI().toString();
			String sent = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			requests.add(exchange.getRequestMethod() + " " + uri + " " + sent + " "
					+ exchange.getRequestHeaders().getFirst("Authorization"));
			int status = 200;
			String body;
			if (uri.startsWith("/token")) {
				status = tokenStatus;
				body = tokenBody;
			}
			else if (uri.startsWith("/me/profile")) {
				body = "{\"emailAddress\":\"tester@example.com\"}";
			}
			else if (uri.startsWith("/me/messages?")) {
				body = "{\"messages\":[{\"id\":\"m2\"},{\"id\":\"m1\"}]}";
			}
			else {
				body = "{\"raw\":\"" + Base64.getUrlEncoder().encodeToString(MAIL.getBytes(StandardCharsets.UTF_8))
						+ "\"}";
			}
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		gateway = new GoogleGmailGateway(JsonMapper.builder().build(), "client", "secret", "http://localhost/callback",
				base + "/token", base + "/me");
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void asksForReadAndSendAccessOnly() {
		assertThat(gateway.authUrl("s1")).startsWith("https://accounts.google.com/o/oauth2/v2/auth?")
			.contains("scope=https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fgmail.readonly+"
					+ "https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fgmail.send&")
			.contains("access_type=offline")
			.contains("state=s1")
			.doesNotContain("secret");
	}

	@Test
	void exchangesCodeAndReadsMail() throws Exception {
		GmailGateway.Tokens tokens = gateway.exchange("code 1");

		assertThat(tokens.refreshToken()).isEqualTo("r");
		assertThat(requests.get(0)).startsWith("POST /token ")
			.contains("grant_type=authorization_code")
			.contains("code=code+1");
		assertThat(gateway.accessToken("r")).isEqualTo("a");
		assertThat(gateway.emailAddress("a")).isEqualTo("tester@example.com");
		assertThat(gateway.messageIds("a", "label:assistant", 20)).containsExactly("m2", "m1");
		assertThat(new String(gateway.rawMessage("a", "m1"), StandardCharsets.UTF_8)).isEqualTo(MAIL);
		assertThat(requests.subList(2, requests.size())).allMatch(r -> r.startsWith("GET ") && r.endsWith("Bearer a"));
		assertThat(requests).anyMatch(r -> r.contains("q=label%3Aassistant"));
		assertThat(requests).anyMatch(r -> r.contains("/me/messages/m1?format=raw"));
	}

	@Test
	void sendPermissionIsRememberedOnlyWhenGranted() throws Exception {
		assertThat(gateway.exchange("c").canSend()).isFalse();
		tokenBody = "{\"access_token\":\"a\",\"refresh_token\":\"r\",\"scope\":\"" + SCOPE
				+ " https://www.googleapis.com/auth/gmail.send\"}";
		assertThat(gateway.exchange("c").canSend()).isTrue();
	}

	@Test
	void sendsTheMessageAsBase64() throws Exception {
		gateway.send("a", "hi".getBytes(StandardCharsets.UTF_8));

		assertThat(requests.get(0)).startsWith("POST /me/messages/send {\"raw\":\"aGk=\"}").endsWith("Bearer a");
	}

	@Test
	void refusesWhenReadScopeWasNotGranted() {
		tokenBody = "{\"access_token\":\"a\",\"refresh_token\":\"r\",\"scope\":\"openid\"}";

		assertThatThrownBy(() -> gateway.exchange("c")).isInstanceOfSatisfying(GmailException.class,
				ex -> assertThat(ex.rejected()).isTrue());
	}

	@Test
	void expiredGrantNeedsReconnectButServerErrorDoesNot() {
		tokenStatus = 400;
		tokenBody = "{\"error\":\"invalid_grant\"}";
		assertThatThrownBy(() -> gateway.accessToken("r")).isInstanceOfSatisfying(GmailException.class,
				ex -> assertThat(ex.rejected()).isTrue());

		tokenStatus = 500;
		assertThatThrownBy(() -> gateway.accessToken("r")).isInstanceOfSatisfying(GmailException.class,
				ex -> assertThat(ex.rejected()).isFalse());
	}

}
