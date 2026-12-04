package com.project.assistant.calendar;

/** 구글 캘린더 호출 실패. rejected면 승인이 만료·거부돼 다시 연결해야 한다. */
public class CalendarException extends Exception {

	private final boolean rejected;

	public CalendarException(String message, boolean rejected) {
		super(message);
		this.rejected = rejected;
	}

	public boolean rejected() {
		return rejected;
	}

}
