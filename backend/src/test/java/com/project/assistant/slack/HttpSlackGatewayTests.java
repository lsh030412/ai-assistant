package com.project.assistant.slack;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/** 로컬 가짜 서버로 Slack 응답을 읽는 방식과 요청 모양을 확인한다. 실제 Slack을 부르지 않는다. */
class HttpSlackGatewayTests {

	private HttpServer server;

	private final List<String> requests = new CopyOnWriteArrayList<>();

	private HttpSlackGateway gateway;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			requests.add(exchange.getRequestURI().getPath() + "?" + body + " auth="
					+ exchange.getRequestHeaders().getFirst("Authorization"));
			String reply = switch (exchange.getRequestURI().getPath()) {
				case "/conversations.history" -> "{\"ok\":true,\"messages\":["
						+ "{\"ts\":\"3.1\",\"user\":\"U1\",\"text\":\"사람 글\"},"
						+ "{\"ts\":\"2.1\",\"user\":\"U2\",\"text\":\"님이 채널에 참여함\",\"subtype\":\"channel_join\"},"
						+ "{\"ts\":\"1.1\",\"bot_id\":\"B1\",\"text\":\"봇 글\"}]}";
				case "/chat.postMessage" -> "{\"ok\":false,\"error\":\"not_in_channel\"}";
				default -> "{\"ok\":true}";
			};
			byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		gateway = new HttpSlackGateway(JsonMapper.builder().build(), "xoxb-test", "",
				"http://127.0.0.1:" + server.getAddress().getPort() + "/");
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void joinMessagesAndBotMessagesAreMarkedAsNotHuman() throws Exception {
		List<SlackGateway.Message> messages = gateway.history("C1", 20);

		assertThat(messages).extracting(SlackGateway.Message::bot).containsExactly(false, true, true);
		assertThat(requests.get(0)).contains("channel=C1").contains("auth=Bearer xoxb-test");
	}

	@Test
	void slackErrorsBecomeExceptionsAndRejectionsAreFlagged() {
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> gateway.postMessage("C1", "hi"))
			.isInstanceOfSatisfying(SlackException.class, ex -> {
				assertThat(ex.rejected()).isTrue();
				assertThat(ex.getMessage()).contains("not_in_channel").doesNotContain("xoxb");
			});
	}

	@Test
	void socketNeedsAnAppToken() {
		assertThat(gateway.socketConfigured()).isFalse();
		org.assertj.core.api.Assertions.assertThatThrownBy(gateway::socketUrl).isInstanceOf(SlackException.class);
	}

}
