package com.project.assistant.slack;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Slack Web API. 토큰은 로그와 오류 문구에 넣지 않는다. */
@Component
public class HttpSlackGateway implements SlackGateway {

	private static final String API = "https://slack.com/api/";

	private final JsonMapper json;

	private final String botToken;

	private final String appToken;

	private final String apiUrl;

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	private final Map<String, String> names = new ConcurrentHashMap<>();

	@Autowired
	public HttpSlackGateway(JsonMapper json, @Value("${app.slack.bot-token}") String botToken,
			@Value("${app.slack.app-token}") String appToken) {
		this(json, botToken, appToken, API);
	}

	/** 테스트가 로컬 가짜 서버를 가리킬 때만 주소를 바꾼다. */
	HttpSlackGateway(JsonMapper json, String botToken, String appToken, String apiUrl) {
		this.json = json;
		this.botToken = botToken.strip();
		this.appToken = appToken.strip();
		this.apiUrl = apiUrl;
	}

	@Override
	public boolean configured() {
		return !botToken.isEmpty();
	}

	@Override
	public boolean socketConfigured() {
		return !appToken.isEmpty() && configured();
	}

	@Override
	public String workspace() throws SlackException {
		JsonNode reply = call("auth.test", botToken, Map.of());
		return reply.path("team").asString("");
	}

	@Override
	public List<Message> history(String channel, int limit) throws SlackException {
		JsonNode reply = call("conversations.history", botToken, Map.of("channel", channel, "limit", String.valueOf(limit)));
		List<Message> result = new ArrayList<>();
		for (JsonNode m : reply.path("messages")) {
			result.add(message(channel, m));
		}
		return result;
	}

	@Override
	public List<Message> replies(String channel, String threadTs) throws SlackException {
		JsonNode reply = call("conversations.replies", botToken,
				Map.of("channel", channel, "ts", threadTs, "limit", "50"));
		List<Message> result = new ArrayList<>();
		for (JsonNode m : reply.path("messages")) {
			if (!m.path("ts").asString("").equals(threadTs)) {
				result.add(message(channel, m));
			}
		}
		return result;
	}

	@Override
	public String userName(String userId) {
		if (userId == null || userId.isBlank()) {
			return "(알 수 없음)";
		}
		return names.computeIfAbsent(userId, id -> {
			try {
				JsonNode user = call("users.info", botToken, Map.of("user", id)).path("user");
				String display = user.path("profile").path("display_name").asString("");
				if (display.isBlank()) {
					display = user.path("real_name").asString("");
				}
				return display.isBlank() ? id : display;
			}
			catch (SlackException ex) {
				return id;
			}
		});
	}

	@Override
	public String socketUrl() throws SlackException {
		if (!socketConfigured()) {
			throw new SlackException("Slack 앱 토큰이 설정되지 않았습니다.", true);
		}
		return call("apps.connections.open", appToken, Map.of()).path("url").asString("");
	}

	@Override
	public void postMessage(String channel, String text) throws SlackException {
		call("chat.postMessage", botToken, Map.of("channel", channel, "text", text));
	}

	private static Message message(String channel, JsonNode m) {
		String thread = m.path("thread_ts").isMissingNode() ? null : m.path("thread_ts").asString();
		// 봇 글과 입장·퇴장 같은 시스템 글(subtype이 있는 것)은 사람이 쓴 글이 아니므로 가져오지 않는다.
		boolean bot = m.has("bot_id") || m.has("subtype");
		return new Message(channel, m.path("ts").asString(""), m.path("user").asString(""), m.path("text").asString(""),
				thread, bot);
	}

	private JsonNode call(String method, String token, Map<String, String> params) throws SlackException {
		if (token.isEmpty()) {
			throw new SlackException("Slack 토큰이 설정되지 않았습니다.", true);
		}
		Map<String, String> form = new LinkedHashMap<>(params);
		String body = form.entrySet()
			.stream()
			.map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
					+ URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
			.collect(Collectors.joining("&"));
		HttpRequest request = HttpRequest.newBuilder(URI.create(apiUrl + method))
			.timeout(Duration.ofSeconds(20))
			.header("Authorization", "Bearer " + token)
			.header("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
			.POST(HttpRequest.BodyPublishers.ofString(body))
			.build();
		try {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() == 429) {
				throw new SlackException("Slack 호출 한도를 넘었습니다. 잠시 뒤 다시 시도합니다.", false);
			}
			JsonNode reply = json.readTree(response.body());
			if (!reply.path("ok").asBoolean(false)) {
				String error = reply.path("error").asString("unknown");
				boolean rejected = switch (error) {
					case "invalid_auth", "not_authed", "account_inactive", "token_revoked", "missing_scope",
							"not_in_channel", "channel_not_found", "no_permission" -> true;
					default -> false;
				};
				throw new SlackException("Slack 응답 오류: " + error, rejected);
			}
			return reply;
		}
		catch (IOException | JacksonException ex) {
			throw new SlackException("Slack에 연결하지 못했습니다.", ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new SlackException("Slack 호출이 중단되었습니다.", ex);
		}
	}

}
