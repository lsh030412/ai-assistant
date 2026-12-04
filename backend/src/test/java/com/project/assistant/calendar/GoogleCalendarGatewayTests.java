package com.project.assistant.calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/** 실제 통신 코드를 로컬 가짜 서버에 붙여 확인한다. 구글에는 접속하지 않는다. */
class GoogleCalendarGatewayTests {

	private static final String ID = "abc@group.calendar.google.com";

	private static final String EVENTS = "/api/calendars/abc%40group.calendar.google.com/events";

	private record Sent(String method, String uri, String body) {
	}

	private final List<Sent> requests = new ArrayList<>();

	private HttpServer server;

	private String url;

	private int postStatus = 200;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			String uri = exchange.getRequestURI().toString();
			String method = exchange.getRequestMethod();
			requests.add(new Sent(method, uri,
					new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
			int status = method.equals("POST") ? postStatus : 200;
			String body = "{}";
			if (uri.contains("syncToken=old")) {
				status = 410;
			}
			else if (method.equals("GET") && !uri.contains("pageToken")) {
				body = "{\"items\":[{\"id\":\"t1\",\"summary\":\"시각\",\"start\":{\"dateTime\":\"2026-12-08T05:00:00Z\"},"
						+ "\"end\":{\"dateTime\":\"2026-12-08T06:00:00Z\"},\"attendees\":[{\"email\":\"x@example.com\"}]},"
						+ "{\"id\":\"gone\",\"status\":\"cancelled\"}],\"nextPageToken\":\"p2\"}";
			}
			else if (method.equals("GET")) {
				body = "{\"items\":[{\"id\":\"d1\",\"summary\":\"이틀\",\"start\":{\"date\":\"2026-12-10\"},"
						+ "\"end\":{\"date\":\"2026-12-12\"}}],\"nextSyncToken\":\"new\"}";
			}
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		url = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private GoogleCalendarGateway gateway(String calendarId) {
		return new GoogleCalendarGateway(JsonMapper.builder().build(), "client", "secret",
				"http://localhost/callback", calendarId, url + "/token", url + "/api");
	}

	@Test
	void onlyASecondaryCalendarIsAllowed() {
		assertThat(gateway(ID).calendarAllowed()).isTrue();
		assertThat(gateway("primary").calendarAllowed()).isFalse();
		assertThat(gateway("someone@gmail.com").calendarAllowed()).isFalse();
		assertThat(gateway("").calendarAllowed()).isFalse();
		assertThat(gateway(ID).authUrl("s")).contains("calendar.events").doesNotContain("secret");
	}

	@Test
	void writesWithoutInvitationsToTheConfiguredCalendarOnly() throws Exception {
		OffsetDateTime start = OffsetDateTime.parse("2026-12-08T14:00:00+09:00");
		CalendarGateway.Body timed = new CalendarGateway.Body("회의", start, null, false, "작업실", null);
		CalendarGateway.Body allDay = new CalendarGateway.Body("휴무", OffsetDateTime.parse("2026-12-10T00:00:00+09:00"),
				OffsetDateTime.parse("2026-12-11T00:00:00+09:00"), true, null, null);

		gateway(ID).insert("a", "e1", timed);
		gateway(ID).update("a", "e1", allDay);
		gateway(ID).delete("a", "e1");

		assertThat(requests).extracting(Sent::method).containsExactly("POST", "PUT", "DELETE");
		assertThat(requests).allSatisfy(sent -> {
			assertThat(sent.uri()).startsWith(EVENTS).endsWith("sendUpdates=none");
			assertThat(sent.body()).doesNotContain("attendees");
		});
		assertThat(requests.get(0).body()).contains("\"id\":\"e1\"", "2026-12-08T05:00:00Z");
		assertThat(requests.get(1).body()).contains("\"date\":\"2026-12-10\"", "\"date\":\"2026-12-12\"");
	}

	@Test
	void insertingAnExistingIdUpdatesIt() throws Exception {
		postStatus = 409;
		OffsetDateTime start = OffsetDateTime.parse("2026-12-08T14:00:00+09:00");

		gateway(ID).insert("a", "e1", new CalendarGateway.Body("회의", start, null, false, null, null));

		assertThat(requests).extracting(Sent::method).containsExactly("POST", "PUT");
		postStatus = 500;
		assertThatThrownBy(() -> gateway(ID).insert("a", "e2",
				new CalendarGateway.Body("회의", start, null, false, null, null)))
			.isInstanceOf(CalendarException.class);
	}

	@Test
	void readsPagesAndStartsOverWhenTheSyncTokenExpired() throws Exception {
		CalendarGateway.Changes changes = gateway(ID).changes("a", "old", OffsetDateTime.parse("2026-11-01T00:00:00Z"));

		assertThat(changes.syncToken()).isEqualTo("new");
		assertThat(changes.items()).extracting(CalendarGateway.Remote::id).containsExactly("t1", "gone", "d1");
		assertThat(changes.items().get(0).body().start().toString()).isEqualTo("2026-12-08T14:00+09:00");
		assertThat(changes.items().get(1).cancelled()).isTrue();
		CalendarGateway.Body days = changes.items().get(2).body();
		assertThat(days.allDay()).isTrue();
		assertThat(days.end().toString()).isEqualTo("2026-12-11T00:00+09:00");
		assertThat(requests.get(1).uri()).contains("timeMin=").doesNotContain("syncToken");
	}

}
