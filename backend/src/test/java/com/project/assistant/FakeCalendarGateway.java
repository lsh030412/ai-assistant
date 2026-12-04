package com.project.assistant;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.project.assistant.calendar.CalendarException;
import com.project.assistant.calendar.CalendarGateway;

/** 테스트용 가짜 구글 캘린더. 캘린더 안의 일정을 메모리에 두고, 부른 쓰기를 기록한다. */
public class FakeCalendarGateway implements CalendarGateway {

	private final Map<String, Body> events = new LinkedHashMap<>();

	/** 다음 changes가 돌려줄 변경 */
	private final List<Remote> pending = new ArrayList<>();

	private final List<String> writes = new ArrayList<>();

	private volatile boolean failing;

	private volatile boolean allowed = true;

	private volatile String lastSyncToken;

	public synchronized void reset() {
		events.clear();
		pending.clear();
		writes.clear();
		failing = false;
		allowed = true;
		lastSyncToken = null;
	}

	public synchronized Map<String, Body> events() {
		return new LinkedHashMap<>(events);
	}

	public synchronized List<String> writes() {
		return List.copyOf(writes);
	}

	public synchronized void changed(Remote remote) {
		pending.add(remote);
	}

	public void failing(boolean value) {
		failing = value;
	}

	public void allowed(boolean value) {
		allowed = value;
	}

	public String lastSyncToken() {
		return lastSyncToken;
	}

	@Override
	public boolean configured() {
		return true;
	}

	@Override
	public boolean calendarAllowed() {
		return allowed;
	}

	@Override
	public String authUrl(String state) {
		return "https://auth.example/calendar?state=" + state;
	}

	@Override
	public Tokens exchange(String code) throws CalendarException {
		if (!code.equals("good-code")) {
			throw new CalendarException("거부", true);
		}
		return new Tokens("calendar-refresh-secret", "access");
	}

	@Override
	public String accessToken(String refreshToken) throws CalendarException {
		check();
		return "access";
	}

	@Override
	public synchronized Changes changes(String accessToken, String syncToken, OffsetDateTime since)
			throws CalendarException {
		check();
		lastSyncToken = syncToken;
		List<Remote> result = List.copyOf(pending);
		pending.clear();
		return new Changes(result, "next-token");
	}

	@Override
	public synchronized Body get(String accessToken, String id) throws CalendarException {
		check();
		return events.get(id);
	}

	@Override
	public synchronized void insert(String accessToken, String id, Body body) throws CalendarException {
		check();
		writes.add("insert " + id);
		events.put(id, body);
	}

	@Override
	public synchronized void update(String accessToken, String id, Body body) throws CalendarException {
		check();
		writes.add("update " + id);
		events.put(id, body);
	}

	@Override
	public synchronized void delete(String accessToken, String id) throws CalendarException {
		check();
		writes.add("delete " + id);
		events.remove(id);
	}

	private void check() throws CalendarException {
		if (failing) {
			throw new CalendarException("구글 캘린더 호출 실패(HTTP 500)", false);
		}
	}

}
