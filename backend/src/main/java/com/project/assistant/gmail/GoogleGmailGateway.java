package com.project.assistant.gmail;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 구글 OAuth와 Gmail REST API. 범위는 읽기(gmail.readonly)와 보내기(gmail.send) 둘뿐이고 메일함은 바꾸지 않는다.
 * 토큰·코드는 로그에 남기지 않는다.
 */
@Component
public class GoogleGmailGateway implements GmailGateway {

	private static final String AUTH = "https://accounts.google.com/o/oauth2/v2/auth";

	private static final String TOKEN = "https://oauth2.googleapis.com/token";

	private static final String API = "https://gmail.googleapis.com/gmail/v1/users/me";

	private final String tokenUrl;

	private final String apiUrl;

	private static final String READ_SCOPE = "https://www.googleapis.com/auth/gmail.readonly";

	private static final String SEND_SCOPE = "https://www.googleapis.com/auth/gmail.send";

	private final JsonMapper json;

	private final String clientId;

	private final String clientSecret;

	private final String redirectUri;

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	@Autowired
	public GoogleGmailGateway(JsonMapper json, @Value("${app.gmail.client-id}") String clientId,
			@Value("${app.gmail.client-secret}") String clientSecret,
			@Value("${app.gmail.redirect-uri}") String redirectUri) {
		this(json, clientId, clientSecret, redirectUri, TOKEN, API);
	}

	/** 테스트가 로컬 가짜 서버를 가리킬 때만 주소를 바꾼다. */
	GoogleGmailGateway(JsonMapper json, String clientId, String clientSecret, String redirectUri, String tokenUrl,
			String apiUrl) {
		this.tokenUrl = tokenUrl;
		this.apiUrl = apiUrl;
		this.json = json;
		this.clientId = clientId.strip();
		this.clientSecret = clientSecret.strip();
		this.redirectUri = redirectUri;
	}

	@Override
	public boolean configured() {
		return !clientId.isEmpty() && !clientSecret.isEmpty();
	}

	@Override
	public String authUrl(String state) {
		Map<String, String> params = new LinkedHashMap<>();
		params.put("client_id", clientId);
		params.put("redirect_uri", redirectUri);
		params.put("response_type", "code");
		params.put("scope", READ_SCOPE + " " + SEND_SCOPE);
		params.put("access_type", "offline");
		params.put("prompt", "consent");
		params.put("state", state);
		return AUTH + "?" + form(params);
	}

	@Override
	public Tokens exchange(String code) throws GmailException {
		JsonNode body = token(Map.of("grant_type", "authorization_code", "code", code, "redirect_uri", redirectUri));
		String refresh = body.path("refresh_token").asString("");
		String access = body.path("access_token").asString("");
		if (refresh.isEmpty() || access.isEmpty()) {
			throw new GmailException("구글이 토큰을 주지 않았습니다. 다시 연결해 주세요.", true);
		}
		// 동의 화면에서 메일 읽기 권한을 빼고 허용한 경우
		String granted = body.path("scope").asString("");
		if (!granted.contains(READ_SCOPE)) {
			throw new GmailException("Gmail 읽기 권한이 허용되지 않았습니다.", true);
		}
		// 보내기를 빼고 허용해도 읽기 연결은 된다.
		return new Tokens(refresh, access, granted.contains(SEND_SCOPE));
	}

	@Override
	public String accessToken(String refreshToken) throws GmailException {
		String access = token(Map.of("grant_type", "refresh_token", "refresh_token", refreshToken))
			.path("access_token")
			.asString("");
		if (access.isEmpty()) {
			throw new GmailException("구글 토큰을 갱신하지 못했습니다.", false);
		}
		return access;
	}

	@Override
	public String emailAddress(String accessToken) throws GmailException {
		return get(accessToken, apiUrl + "/profile").path("emailAddress").asString("");
	}

	@Override
	public List<String> messageIds(String accessToken, String query, int max) throws GmailException {
		JsonNode body = get(accessToken, apiUrl + "/messages?" + form(Map.of("q", query, "maxResults", String.valueOf(max))));
		List<String> ids = new ArrayList<>();
		body.path("messages").forEach(message -> ids.add(message.path("id").asString("")));
		return ids;
	}

	@Override
	public byte[] rawMessage(String accessToken, String id) throws GmailException {
		JsonNode body = get(accessToken,
				apiUrl + "/messages/" + URLEncoder.encode(id, StandardCharsets.UTF_8) + "?format=raw");
		try {
			return Base64.getUrlDecoder().decode(body.path("raw").asString(""));
		}
		catch (IllegalArgumentException ex) {
			throw new GmailException("메일 원본을 읽지 못했습니다.", false);
		}
	}

	@Override
	public void send(String accessToken, byte[] raw) throws GmailException {
		HttpRequest request = HttpRequest.newBuilder(URI.create(apiUrl + "/messages/send"))
			.timeout(Duration.ofSeconds(30))
			.header("Authorization", "Bearer " + accessToken)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(
					json.writeValueAsString(Map.of("raw", Base64.getUrlEncoder().encodeToString(raw)))))
			.build();
		HttpResponse<String> response;
		try {
			response = send(request);
		}
		catch (GmailException ex) {
			// 응답을 못 받았으면 이미 나갔을 수도 있다.
			throw new GmailException("보냈는지 확인하지 못했습니다. Gmail 보낸편지함을 확인한 뒤 다시 시도하세요.", false);
		}
		if (response.statusCode() != 200) {
			throw new GmailException("Gmail이 보내기를 거절했습니다(HTTP " + response.statusCode() + ").",
					response.statusCode() == 401);
		}
	}

	private JsonNode token(Map<String, String> params) throws GmailException {
		Map<String, String> all = new LinkedHashMap<>(params);
		all.put("client_id", clientId);
		all.put("client_secret", clientSecret);
		HttpRequest request = HttpRequest.newBuilder(URI.create(tokenUrl))
			.timeout(Duration.ofSeconds(30))
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString(form(all)))
			.build();
		HttpResponse<String> response = send(request);
		if (response.statusCode() == 400 || response.statusCode() == 401) {
			// 오류 코드만 쓴다(invalid_grant, invalid_client 등). 본문 전체는 남기지 않는다.
			String error = parse(response.body()).path("error").asString("unknown");
			throw new GmailException("구글 인증이 거부되었습니다(" + error + "). 다시 연결해 주세요.", true);
		}
		if (response.statusCode() != 200) {
			throw new GmailException("구글 인증 서버 오류(HTTP " + response.statusCode() + ")", false);
		}
		return parse(response.body());
	}

	private JsonNode get(String accessToken, String url) throws GmailException {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
			.timeout(Duration.ofSeconds(30))
			.header("Authorization", "Bearer " + accessToken)
			.GET()
			.build();
		HttpResponse<String> response = send(request);
		if (response.statusCode() != 200) {
			throw new GmailException("Gmail 호출 실패(HTTP " + response.statusCode() + ")", response.statusCode() == 401);
		}
		return parse(response.body());
	}

	private HttpResponse<String> send(HttpRequest request) throws GmailException {
		try {
			return client.send(request, HttpResponse.BodyHandlers.ofString());
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new GmailException("Gmail 호출이 중단되었습니다.", false);
		}
		catch (IOException ex) {
			throw new GmailException("구글에 연결하지 못했습니다.", false);
		}
	}

	private JsonNode parse(String body) throws GmailException {
		try {
			return json.readTree(body);
		}
		catch (JacksonException ex) {
			throw new GmailException("구글 응답을 읽지 못했습니다.", false);
		}
	}

	private static String form(Map<String, String> params) {
		return params.entrySet()
			.stream()
			.map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
			.collect(Collectors.joining("&"));
	}

}
