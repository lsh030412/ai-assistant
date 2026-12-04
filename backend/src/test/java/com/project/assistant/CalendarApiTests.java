package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.Test;

import com.project.assistant.calendar.CalendarGateway.Body;
import com.project.assistant.calendar.CalendarGateway.Remote;

import tools.jackson.databind.JsonNode;

/** 단계 6B: 구글 캘린더 연결, 동기화, 승인 뒤 쓰기, 되돌리기. 가짜 구글을 쓴다. */
class CalendarApiTests extends ScheduleTestBase {

	private void connect() throws Exception {
		String url = JSON.readTree(post("/api/calendar/google/connect", "").body()).path("authUrl").asString();
		String state = url.substring(url.indexOf("state=") + 6);
		HttpResponse<String> callback = send(
				request("/api/calendar/google/callback?code=good-code&state=" + state).GET());
		assertThat(callback.statusCode()).isEqualTo(302);
		assertThat(callback.headers().firstValue("Location").orElse("")).endsWith("/settings?calendar=connected");
	}

	private JsonNode sync() throws Exception {
		HttpResponse<String> response = post("/api/calendar/google/sync", "");
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private HttpResponse<String> approve(JsonNode item) throws Exception {
		return post("/api/approvals/" + item.path("id").asLong() + "/approve", "");
	}

	private JsonNode only() throws Exception {
		JsonNode items = getJson("/api/events").path("items");
		assertThat(items.size()).isEqualTo(1);
		return items.get(0);
	}

	private long lastAction() throws Exception {
		return getJson("/api/actions").path("items").get(0).path("id").asLong();
	}

	private HttpResponse<String> undo(long action) throws Exception {
		return post("/api/actions/" + action + "/undo", "");
	}

	private static Body body(String title, String start) {
		return new Body(title, OffsetDateTime.parse(start), OffsetDateTime.parse(start).plusHours(1), false, null, null);
	}

	@Test
	void connectsOnceAndNeverShowsTheToken() throws Exception {
		assertThat(getJson("/api/calendar/google/status").path("connected").asBoolean()).isFalse();
		assertThat(post("/api/calendar/google/sync", "").statusCode()).isEqualTo(409);
		HttpResponse<String> forged = send(request("/api/calendar/google/callback?code=good-code&state=made-up").GET());
		assertThat(forged.headers().firstValue("Location").orElse("")).endsWith("calendar=failed");

		connect();

		HttpResponse<String> status = send(request("/api/calendar/google/status").GET());
		assertThat(status.body()).contains("\"connected\":true").doesNotContain("secret");
	}

	@Test
	void refusesACalendarThatIsNotDedicated() throws Exception {
		calendar.allowed(false);
		HttpResponse<String> response = post("/api/calendar/google/connect", "");
		assertThat(response.statusCode()).isEqualTo(503);
		assertThat(JSON.readTree(response.body()).path("code").asString()).isEqualTo("CALENDAR_UNAVAILABLE");
	}

	@Test
	void googleChangesOnlyAfterApprovalAndCanBeUndone() throws Exception {
		connect();
		long eventId = create("납품 회의", "2026-12-08T14:00:00+09:00", null).path("id").asLong();

		assertThat(sync().path("exportedOrPending").asInt()).isEqualTo(1);
		assertThat(sync().path("exportedOrPending").asInt()).isZero();

		assertThat(calendar.writes()).isEmpty();
		assertThat(only().path("syncState").asString()).isEqualTo("PENDING_EXPORT");
		JsonNode item = approval("calendar", "PENDING");
		assertThat(item.path("calendarOp").asString()).isEqualTo("CREATE");
		assertThat(item.path("event").path("id").asLong()).isEqualTo(eventId);

		assertThat(approve(item).statusCode()).isEqualTo(200);

		assertThat(calendar.events()).hasSize(1);
		assertThat(only().path("syncState").asString()).isEqualTo("SYNCED");
		assertThat(getJson("/api/actions").path("items").get(0).path("kind").asString())
			.isEqualTo("EVENT_GOOGLE_WRITE");

		assertThat(undo(lastAction()).statusCode()).isEqualTo(200);
		assertThat(calendar.events()).isEmpty();
		assertThat(only().path("title").asString()).isEqualTo("납품 회의");
		assertThat(approval("calendar", "PENDING").path("id").asLong()).isEqualTo(item.path("id").asLong());
	}

	@Test
	void updateAndDeleteGoThroughApprovalAndUndoRestoresGoogle() throws Exception {
		connect();
		long id = create("처음", "2026-12-08T14:00:00+09:00", null).path("id").asLong();
		sync();
		approve(approval("calendar", "PENDING"));
		long createAction = lastAction();
		String googleId = calendar.events().keySet().iterator().next();

		put("/api/events/" + id, event("바꿈", "2026-12-08T16:00:00+09:00", null));
		assertThat(only().path("syncState").asString()).isEqualTo("PENDING_EXPORT");
		assertThat(sync().path("exportedOrPending").asInt()).isEqualTo(1);
		assertThat(calendar.events().get(googleId).title()).isEqualTo("처음");
		approve(approval("calendar", "PENDING"));
		assertThat(calendar.events().get(googleId).title()).isEqualTo("바꿈");
		long updateAction = lastAction();

		// 뒤에 한 쓰기를 두고 앞의 것을 되돌리지 못한다.
		assertThat(undo(createAction).statusCode()).isEqualTo(409);
		assertThat(undo(updateAction).statusCode()).isEqualTo(200);
		assertThat(calendar.events().get(googleId).title()).isEqualTo("처음");

		// 지우기: 승인 전에는 구글에 남고, 승인 후 지워지며, 되돌리면 다시 생긴다.
		assertThat(send(request("/api/events/" + id).DELETE()).statusCode()).isEqualTo(204);
		sync();
		JsonNode delete = approval("calendar", "PENDING");
		assertThat(delete.path("calendarOp").asString()).isEqualTo("DELETE");
		assertThat(calendar.events()).containsKey(googleId);
		assertThat(approve(delete).statusCode()).isEqualTo(200);
		assertThat(calendar.events()).isEmpty();
		assertThat(undo(lastAction()).statusCode()).isEqualTo(200);
		assertThat(calendar.events()).containsKey(googleId);
		assertThat(getJson("/api/events").path("total").asInt()).isZero();
	}

	@Test
	void rejectedWriteIsNotProposedAgainUntilTheEventChanges() throws Exception {
		connect();
		long id = create("보류", "2026-12-08T14:00:00+09:00", null).path("id").asLong();
		sync();
		post("/api/approvals/" + approval("calendar", "PENDING").path("id").asLong() + "/reject", "");

		assertThat(sync().path("exportedOrPending").asInt()).isZero();
		assertThat(only().path("syncState").asString()).isEqualTo("LOCAL_ONLY");

		put("/api/events/" + id, event("다시", "2026-12-08T14:00:00+09:00", null));
		assertThat(sync().path("exportedOrPending").asInt()).isEqualTo(1);
		assertThat(calendar.writes()).isEmpty();
	}

	@Test
	void failedWriteStaysPending() throws Exception {
		connect();
		create("실패", "2026-12-08T14:00:00+09:00", null);
		sync();
		JsonNode item = approval("calendar", "PENDING");
		calendar.failing(true);

		HttpResponse<String> response = approve(item);

		assertThat(response.statusCode()).isEqualTo(502);
		assertThat(JSON.readTree(response.body()).path("code").asString()).isEqualTo("CALENDAR_ERROR");
		approval("calendar", "PENDING");
		assertThat(getJson("/api/actions").path("total").asInt()).isZero();
		assertThat(post("/api/calendar/google/sync", "").statusCode()).isEqualTo(503);
	}

	@Test
	void automaticLevelWritesAtSyncTime() throws Exception {
		connect();
		put("/api/settings/autonomy", "{\"googleCalendarWrite\":\"NOTIFY\"}");
		create("자동", "2026-12-08T14:00:00+09:00", null);

		sync();

		assertThat(calendar.events()).hasSize(1);
		assertThat(only().path("syncState").asString()).isEqualTo("SYNCED");
		assertThat(getJson("/api/actions").path("items").get(0).path("autonomy").asString()).isEqualTo("NOTIFY");
	}

	@Test
	void importsGoogleEventsOnceAndKeepsThemReadOnly() throws Exception {
		connect();
		calendar.changed(new Remote("g1", false, body("구글 일정", "2026-12-10T10:00:00+09:00")));

		assertThat(sync().path("imported").asInt()).isEqualTo(1);
		calendar.changed(new Remote("g1", false, body("구글 일정", "2026-12-10T10:00:00+09:00")));
		assertThat(sync().path("skippedDuplicates").asInt()).isEqualTo(1);
		assertThat(calendar.lastSyncToken()).isEqualTo("next-token");

		JsonNode event = only();
		assertThat(event.path("origin").asString()).isEqualTo("google");
		assertThat(event.path("syncState").asString()).isEqualTo("IMPORTED");
		long id = event.path("id").asLong();
		HttpResponse<String> change = put("/api/events/" + id, event("x", "2026-12-10T10:00:00+09:00", null));
		assertThat(change.statusCode()).isEqualTo(409);
		assertThat(JSON.readTree(change.body()).path("code").asString()).isEqualTo("READ_ONLY");
		assertThat(getJson("/api/approvals?type=calendar").path("total").asInt()).isZero();

		calendar.changed(new Remote("g1", false, body("옮김", "2026-12-11T10:00:00+09:00")));
		sync();
		assertThat(only().path("title").asString()).isEqualTo("옮김");
		calendar.changed(new Remote("g1", true, null));
		assertThat(sync().path("removed").asInt()).isEqualTo(1);
		assertThat(getJson("/api/events").path("total").asInt()).isZero();
	}

	@Test
	void appEventsFollowChangesAndRemovalMadeInGoogle() throws Exception {
		connect();
		create("앱 일정", "2026-12-08T14:00:00+09:00", null);
		sync();
		approve(approval("calendar", "PENDING"));
		String googleId = calendar.events().keySet().iterator().next();

		// 앱이 쓴 것이 그대로 돌아오면(끝 시각은 구글이 1시간으로) 바꾸지 않는다.
		calendar.changed(new Remote(googleId, false, body("앱 일정", "2026-12-08T14:00:00+09:00")));
		assertThat(sync().path("skippedDuplicates").asInt()).isEqualTo(1);
		assertThat(only().path("end").isNull() || only().path("end").isMissingNode()).isTrue();

		calendar.changed(new Remote(googleId, false, body("구글에서 바꿈", "2026-12-09T16:00:00+09:00")));
		JsonNode result = sync();
		assertThat(result.path("imported").asInt()).isEqualTo(1);
		assertThat(result.path("exportedOrPending").asInt()).isZero();
		assertThat(only().path("title").asString()).isEqualTo("구글에서 바꿈");
		assertThat(only().path("start").asString()).startsWith("2026-12-09T16:00");
		assertThat(only().path("origin").asString()).isEqualTo("manual");
		assertThat(only().path("syncState").asString()).isEqualTo("SYNCED");

		calendar.changed(new Remote(googleId, true, null));
		result = sync();
		assertThat(result.path("removed").asInt()).isEqualTo(1);
		assertThat(result.path("exportedOrPending").asInt()).isZero();
		assertThat(getJson("/api/events").path("total").asInt()).isZero();
	}

	@Test
	void unsentAppChangesWinOverGoogle() throws Exception {
		connect();
		long id = create("원래", "2026-12-08T14:00:00+09:00", null).path("id").asLong();
		sync();
		approve(approval("calendar", "PENDING"));
		String googleId = calendar.events().keySet().iterator().next();
		put("/api/events/" + id, event("앱에서 고침", "2026-12-08T15:00:00+09:00", null));

		calendar.changed(new Remote(googleId, false, body("구글에서 고침", "2026-12-08T17:00:00+09:00")));
		sync();
		assertThat(only().path("title").asString()).isEqualTo("앱에서 고침");

		// 승인 대기 중에 구글에서 지워지면: 일정을 남기고 새로 올리는 것으로 바꾼다.
		calendar.changed(new Remote(googleId, true, null));
		sync();
		assertThat(only().path("title").asString()).isEqualTo("앱에서 고침");
		assertThat(approval("calendar", "PENDING").path("calendarOp").asString()).isEqualTo("CREATE");
	}

	@Test
	void undoingAWriteDoesNotPullTheOldValueBackIntoTheApp() throws Exception {
		connect();
		long id = create("원래", "2026-12-08T14:00:00+09:00", null).path("id").asLong();
		sync();
		approve(approval("calendar", "PENDING"));
		String googleId = calendar.events().keySet().iterator().next();
		put("/api/events/" + id, event("새 제목", "2026-12-08T14:00:00+09:00", null));
		sync();
		approve(approval("calendar", "PENDING"));
		assertThat(undo(lastAction()).statusCode()).isEqualTo(200);

		calendar.changed(new Remote(googleId, false, body("원래", "2026-12-08T14:00:00+09:00")));
		sync();

		assertThat(only().path("title").asString()).isEqualTo("새 제목");
	}

	@Test
	void approvedAiEventCannotBeUndoneWhileItIsInGoogle() throws Exception {
		uploadWithEvent();
		connect();
		assertThat(sync().path("exportedOrPending").asInt()).isZero();
		approve(approval("event", "PENDING"));
		long eventAction = lastAction();
		sync();
		approve(approval("calendar", "PENDING"));
		long writeAction = lastAction();

		assertThat(undo(eventAction).statusCode()).isEqualTo(409);

		assertThat(undo(writeAction).statusCode()).isEqualTo(200);
		assertThat(undo(eventAction).statusCode()).isEqualTo(200);
		assertThat(getJson("/api/approvals?type=calendar&status=PENDING").path("total").asInt()).isZero();
		assertThat(calendar.events()).isEmpty();
	}

}
