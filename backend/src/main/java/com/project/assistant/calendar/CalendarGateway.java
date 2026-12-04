package com.project.assistant.calendar;

import java.time.OffsetDateTime;
import java.util.List;

/** 전용 캘린더 하나에 대한 호출. 참석자를 보내는 방법이 없다. */
public interface CalendarGateway {

	record Tokens(String refreshToken, String accessToken) {
	}

	/** 구글에 쓰는 내용. 시각은 앱의 규칙(종일 일정의 끝은 마지막 날) 그대로 준다. */
	record Body(String title, OffsetDateTime start, OffsetDateTime end, boolean allDay, String location, String note) {
	}

	/** cancelled면 body는 null이다. */
	record Remote(String id, boolean cancelled, Body body) {
	}

	record Changes(List<Remote> items, String syncToken) {
	}

	/** OAuth 클라이언트 설정이 있는지 */
	boolean configured();

	/** 설정한 캘린더가 보조 캘린더인지. 아니면 어떤 호출도 하지 않는다. */
	boolean calendarAllowed();

	String authUrl(String state);

	Tokens exchange(String code) throws CalendarException;

	String accessToken(String refreshToken) throws CalendarException;

	/** syncToken이 없거나 만료됐으면 since 이후를 처음부터 읽는다. */
	Changes changes(String accessToken, String syncToken, OffsetDateTime since) throws CalendarException;

	/** @return 없거나 지워졌으면 null */
	Body get(String accessToken, String id) throws CalendarException;

	/** 정한 id로 만든다. 같은 id가 이미 있으면(지운 것 포함) 그 내용으로 바꾼다. */
	void insert(String accessToken, String id, Body body) throws CalendarException;

	void update(String accessToken, String id, Body body) throws CalendarException;

	/** 이미 없으면 성공으로 본다. */
	void delete(String accessToken, String id) throws CalendarException;

}
