package com.project.assistant.calendar;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.project.assistant.common.Zones;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 구글 OAuth와 Calendar REST API. 범위는 calendar.events 하나이고 설정한 보조 캘린더 경로만 부른다.
 * 쓰기에는 항상 sendUpdates=none을 붙이고 참석자 필드를 보내지 않는다. 토큰·코드·캘린더 ID는 로그에 남기지 않는다.
 */
@Component
public class GoogleCalendarGateway implements CalendarGateway {

	private static final String AUTH = "https://accounts.google.com/o/oauth2/v2/auth";

	private static final String TOKEN = "https://oauth2.googleapis.com/token";

	private static final String API = "https://www.googleapis.com/calendar/v3";

	private static final String SCOPE = "https://www.googleapis.com/auth/calendar.events";

	/** 개인 기본 캘린더(계정 주소, primary)를 실수로 쓰지 않기 위해 보조 캘린더만 받는다. */
	private static final String SECONDARY_SUFFIX = "@group.calendar.google.com";

	private static final int MAX_PAGES = 20;

	private final JsonMapper json;

	private final String clientId;

	private final String clientSecret;

	private final String redirectUri;

	private final String calendarId;

	private final String tokenUrl;

	private final String apiUrl;

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	@Autowired
	public GoogleCalendarGateway(JsonMapper json, @Value("${app.gmail.client-id}") String clientId,
			@Value("${app.gmail.client-secret}") String clientSecret,
			@Value("${app.calendar.redirect-uri}") String redirectUri, @Value("${app.calendar.id}") String calendarId) {
		this(json, clientId, clientSecret, redirectUri, calendarId, TOKEN, API);
	}

	/** 테스트가 로컬 가짜 서버를 가리킬 때만 주소를 바꾼다. */
	GoogleCalendarGateway(JsonMapper json, String clientId, String clientSecret, String redirectUri,
			String calendarId, String tokenUrl, String apiUrl) {
		this.json = json;
		this.clientId = clientId.strip();
		this.clientSecret = clientSecret.strip();
		this.redirectUri = redirectUri;
		this.calendarId = calendarId.strip();
		this.tokenUrl = tokenUrl;
		this.apiUrl = apiUrl;
	}

	@Override
	public boolean configured() {
		return !clientId.isEmpty() && !clientSecret.isEmpty();
	}

	@Override
	public boolean calendarAllowed() {
		return calendarId.endsWith(SECONDARY_SUFFIX) && calendarId.length() > SECONDARY_SUFFIX.length();
	}

	@Override
	public String authUrl(String state) {
		Map<String, String> params = new LinkedHashMap<>();
		params.put("client_id", clientId);
		params.put("redirect_uri", redirectUri);
		params.put("response_type", "code");
		params.put("scope", SCOPE);
		params.put("access_type", "offline");
		params.put("prompt", "consent");
		params.put("state", state);
		return AUTH + "?" + form(params);
	}

	@Override
	public Tokens exchange(String code) throws CalendarException {
		JsonNode body = token(Map.of("grant_type", "authorization_code", "code", code, "redirect_uri", redirectUri));
		String refresh = body.path("refresh_token").asString("");
		String access = body.path("access_token").asString("");
		if (refresh.isEmpty() || access.isEmpty()) {
			throw new CalendarException("구글이 토큰을 주지 않았습니다. 다시 연결해 주세요.", true);
		}
		if (!body.path("scope").asString("").contains(SCOPE)) {
			throw new CalendarException("캘린더 권한이 허용되지 않았습니다.", true);
		}
		return new Tokens(refresh, access);
	}

	@Override
	public String accessToken(String refreshToken) throws CalendarException {
		String access = token(Map.of("grant_type", "refresh_token", "refresh_token", refreshToken))
			.path("access_token")
			.asString("");
		if (access.isEmpty()) {
			throw new CalendarException("구글 토큰을 갱신하지 못했습니다.", false);
		}
		return access;
	}

	@Override
	public Changes changes(String accessToken, String syncToken, OffsetDateTime since) throws CalendarException {
		List<Remote> items = new ArrayList<>();
		String page = null;
		String token = syncToken;
		for (int i = 0; i < MAX_PAGES; i++) {
			Map<String, String> query = new LinkedHashMap<>();
			query.put("singleEvents", "true");
			query.put("showDeleted", "true");
			query.put("maxResults", "250");
			if (token != null) {
				query.put("syncToken", token);
			}
			else {
				query.put("timeMin", since.toInstant().toString());
			}
			if (page != null) {
				query.put("pageToken", page);
			}
			HttpResponse<String> response = call("GET", events() + "?" + form(query), accessToken, null);
			// 410: syncToken 만료. 처음부터 다시 읽는다.
			if (response.statusCode() == 410 && token != null) {
				token = null;
				page = null;
				items.clear();
				continue;
			}
			JsonNode body = ok(response);
			for (JsonNode item : body.path("items")) {
				Remote remote = remote(item);
				if (remote != null) {
					items.add(remote);
				}
			}
			page = body.path("nextPageToken").asString("");
			if (page.isEmpty()) {
				String next = body.path("nextSyncToken").asString("");
				return new Changes(items, next.isEmpty() ? null : next);
			}
		}
		throw new CalendarException("가져올 일정이 너무 많습니다.", false);
	}

	@Override
	public Body get(String accessToken, String id) throws CalendarException {
		HttpResponse<String> response = call("GET", event(id), accessToken, null);
		if (response.statusCode() == 404 || response.statusCode() == 410) {
			return null;
		}
		Remote remote = remote(ok(response));
		return remote == null ? null : remote.body();
	}

	@Override
	public void insert(String accessToken, String id, Body body) throws CalendarException {
		Map<String, Object> payload = payload(body);
		payload.put("id", id);
		HttpResponse<String> response = call("POST", events() + "?sendUpdates=none", accessToken, payload);
		if (response.statusCode() == 409) {
			update(accessToken, id, body);
			return;
		}
		ok(response);
	}

	@Override
	public void update(String accessToken, String id, Body body) throws CalendarException {
		ok(call("PUT", event(id) + "?sendUpdates=none", accessToken, payload(body)));
	}

	@Override
	public void delete(String accessToken, String id) throws CalendarException {
		HttpResponse<String> response = call("DELETE", event(id) + "?sendUpdates=none", accessToken, null);
		int status = response.statusCode();
		if (status != 200 && status != 204 && status != 404 && status != 410) {
			throw failure(status);
		}
	}

	private String events() {
		return apiUrl + "/calendars/" + encode(calendarId) + "/events";
	}

	private String event(String id) {
		return events() + "/" + encode(id);
	}

	/** 참석자(attendees) 항목은 만들지 않는다. */
	private static Map<String, Object> payload(Body body) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("status", "confirmed");
		payload.put("summary", body.title());
		payload.put("location", body.location() == null ? "" : body.location());
		payload.put("description", body.note() == null ? "" : body.note());
		if (body.allDay()) {
			LocalDate first = date(body.start());
			LocalDate last = body.end() == null ? first : date(body.end());
			payload.put("start", Map.of("date", first.toString()));
			payload.put("end", Map.of("date", last.plusDays(1).toString()));
		}
		else {
			OffsetDateTime end = body.end() == null ? body.start().plusHours(1) : body.end();
			payload.put("start", Map.of("dateTime", body.start().toInstant().toString(), "timeZone", "Asia/Seoul"));
			payload.put("end", Map.of("dateTime", end.toInstant().toString(), "timeZone", "Asia/Seoul"));
		}
		return payload;
	}

	/** 제목·시각·장소·설명만 읽는다. 시각을 알 수 없는 항목은 null. */
	private static Remote remote(JsonNode item) {
		String id = item.path("id").asString("");
		if (id.isEmpty()) {
			return null;
		}
		if (item.path("status").asString("").equals("cancelled")) {
			return new Remote(id, true, null);
		}
		try {
			boolean allDay = item.path("start").has("date");
			OffsetDateTime start;
			OffsetDateTime end;
			if (allDay) {
				LocalDate first = LocalDate.parse(item.path("start").path("date").asString(""));
				LocalDate last = LocalDate.parse(item.path("end").path("date").asString("")).minusDays(1);
				start = first.atStartOfDay(Zones.KST).toOffsetDateTime();
				end = last.isAfter(first) ? last.atStartOfDay(Zones.KST).toOffsetDateTime() : null;
			}
			else {
				start = kst(item.path("start").path("dateTime").asString(""));
				end = kst(item.path("end").path("dateTime").asString(""));
			}
			String title = item.path("summary").asString("").strip();
			return new Remote(id, false, new Body(title.isEmpty() ? "(제목 없음)" : title, start, end, allDay,
					text(item, "location"), text(item, "description")));
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

	private static String text(JsonNode item, String field) {
		String value = item.path(field).asString("").strip();
		return value.isEmpty() ? null : value;
	}

	private static OffsetDateTime kst(String value) {
		return OffsetDateTime.parse(value).atZoneSameInstant(Zones.KST).toOffsetDateTime();
	}

	private static LocalDate date(OffsetDateTime time) {
		return time.atZoneSameInstant(Zones.KST).toLocalDate();
	}

	private JsonNode token(Map<String, String> params) throws CalendarException {
		Map<String, String> all = new LinkedHashMap<>(params);
		all.put("client_id", clientId);
		all.put("client_secret", clientSecret);
		HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(tokenUrl))
			.timeout(Duration.ofSeconds(30))
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString(form(all)))
			.build());
		if (response.statusCode() == 400 || response.statusCode() == 401) {
			throw new CalendarException("구글 인증이 거부되었습니다("
					+ parse(response.body()).path("error").asString("unknown") + "). 다시 연결해 주세요.", true);
		}
		if (response.statusCode() != 200) {
			throw new CalendarException("구글 인증 서버 오류(HTTP " + response.statusCode() + ")", false);
		}
		return parse(response.body());
	}

	private HttpResponse<String> call(String method, String url, String accessToken, Map<String, Object> payload)
			throws CalendarException {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
			.timeout(Duration.ofSeconds(30))
			.header("Authorization", "Bearer " + accessToken);
		if (payload == null) {
			request.method(method, HttpRequest.BodyPublishers.noBody());
		}
		else {
			request.header("Content-Type", "application/json; charset=utf-8")
				.method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)));
		}
		return send(request.build());
	}

	private JsonNode ok(HttpResponse<String> response) throws CalendarException {
		if (response.statusCode() != 200) {
			throw failure(response.statusCode());
		}
		return parse(response.body());
	}

	private static CalendarException failure(int status) {
		return new CalendarException("구글 캘린더 호출 실패(HTTP " + status + ")", status == 401);
	}

	private HttpResponse<String> send(HttpRequest request) throws CalendarException {
		try {
			return client.send(request, HttpResponse.BodyHandlers.ofString());
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new CalendarException("구글 캘린더 호출이 중단되었습니다.", false);
		}
		catch (IOException ex) {
			throw new CalendarException("구글에 연결하지 못했습니다.", false);
		}
	}

	private JsonNode parse(String body) throws CalendarException {
		try {
			return json.readTree(body);
		}
		catch (JacksonException ex) {
			throw new CalendarException("구글 응답을 읽지 못했습니다.", false);
		}
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	private static String form(Map<String, String> params) {
		return params.entrySet()
			.stream()
			.map(e -> e.getKey() + "=" + encode(e.getValue()))
			.collect(Collectors.joining("&"));
	}

}
