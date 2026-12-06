package com.project.assistant.slack;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Slack Socket Mode 수신. 입력 채널의 새 메시지만 {@link SlackService#receive}로 넘긴다.
 * 받은 이벤트는 바로 확인(ack)하고, 끊어지면 간격을 늘려 가며 다시 연결한다. Slack에는 아무것도 쓰지 않는다.
 */
@Component
public class SlackSocket {

	private static final Logger log = LoggerFactory.getLogger(SlackSocket.class);

	private final SlackGateway gateway;

	private final SlackService service;

	private final JsonMapper json;

	private final boolean enabled;

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	private final AtomicBoolean connected = new AtomicBoolean();

	private volatile boolean stopped;

	private volatile WebSocket socket;

	private Thread thread;

	public SlackSocket(SlackGateway gateway, SlackService service, JsonMapper json,
			@Value("${app.slack.socket-enabled}") boolean enabled) {
		this.gateway = gateway;
		this.service = service;
		this.json = json;
		this.enabled = enabled;
		service.attach(this);
	}

	public boolean connected() {
		return connected.get();
	}

	@EventListener(ApplicationReadyEvent.class)
	void start() {
		if (!enabled || !gateway.socketConfigured() || service.inputChannelCount() == 0) {
			return;
		}
		thread = new Thread(this::loop, "slack-socket");
		thread.setDaemon(true);
		thread.start();
	}

	@PreDestroy
	void stop() {
		stopped = true;
		WebSocket current = socket;
		if (current != null) {
			current.abort();
		}
		if (thread != null) {
			thread.interrupt();
		}
	}

	private void loop() {
		long wait = 2_000;
		while (!stopped) {
			try {
				String url = gateway.socketUrl();
				Listener listener = new Listener();
				socket = client.newWebSocketBuilder().buildAsync(URI.create(url), listener).join();
				wait = 2_000;
				listener.closed.join();
			}
			catch (SlackException ex) {
				log.warn("Slack 실시간 연결 실패: {}", ex.getMessage());
				service.touch(ex.getMessage());
				if (ex.rejected()) {
					wait = 5 * 60_000;
				}
			}
			catch (RuntimeException ex) {
				log.warn("Slack 실시간 연결이 끊겼습니다: {}", ex.getClass().getSimpleName());
			}
			connected.set(false);
			if (stopped) {
				return;
			}
			try {
				Thread.sleep(wait);
			}
			catch (InterruptedException ex) {
				return;
			}
			wait = Math.min(wait * 2, 60_000);
		}
	}

	private final class Listener implements WebSocket.Listener {

		final java.util.concurrent.CompletableFuture<Void> closed = new java.util.concurrent.CompletableFuture<>();

		private final StringBuilder buffer = new StringBuilder();

		@Override
		public void onOpen(WebSocket webSocket) {
			webSocket.request(1);
		}

		@Override
		public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
			buffer.append(data);
			if (last) {
				String text = buffer.toString();
				buffer.setLength(0);
				handle(webSocket, text);
			}
			webSocket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
			connected.set(false);
			closed.complete(null);
			return null;
		}

		@Override
		public void onError(WebSocket webSocket, Throwable error) {
			connected.set(false);
			closed.complete(null);
		}

		private void handle(WebSocket webSocket, String text) {
			try {
				JsonNode envelope = json.readTree(text);
				String type = envelope.path("type").asString("");
				if (type.equals("hello")) {
					connected.set(true);
					return;
				}
				if (type.equals("disconnect")) {
					webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "reconnect");
					return;
				}
				String envelopeId = envelope.path("envelope_id").asString("");
				if (!envelopeId.isEmpty()) {
					// 먼저 확인해 Slack이 같은 이벤트를 다시 보내지 않게 한다.
					webSocket.sendText("{\"envelope_id\":\"" + envelopeId.replaceAll("[^A-Za-z0-9-]", "") + "\"}", true);
				}
				if (type.equals("events_api")) {
					JsonNode event = envelope.path("payload").path("event");
					if (event.path("type").asString("").equals("message") && event.path("subtype").isMissingNode()) {
						String thread = event.path("thread_ts").isMissingNode() ? null : event.path("thread_ts").asString();
						service.receive(new SlackGateway.Message(event.path("channel").asString(""),
								event.path("ts").asString(""), event.path("user").asString(""),
								event.path("text").asString(""), thread, event.has("bot_id")));
					}
				}
			}
			catch (RuntimeException ex) {
				log.warn("Slack 이벤트 처리 실패: {}", ex.getClass().getSimpleName());
			}
		}

	}

}
