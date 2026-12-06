package com.project.assistant.slack;

/** Slack 호출 실패. {@code rejected}는 토큰·권한 문제처럼 다시 해도 소용없는 거부. */
public class SlackException extends Exception {

	private final boolean rejected;

	public SlackException(String message, boolean rejected) {
		super(message);
		this.rejected = rejected;
	}

	public SlackException(String message, Throwable cause) {
		super(message, cause);
		this.rejected = false;
	}

	public boolean rejected() {
		return rejected;
	}

}
