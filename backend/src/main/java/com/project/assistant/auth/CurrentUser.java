package com.project.assistant.auth;

/** 지금 처리 중인 요청을 보낸 사람. 뒤에서 도는 작업(분석, 알림 점검)과 로그인을 끈 설치에서는 null이다. */
public final class CurrentUser {

	private static final ThreadLocal<Long> ID = new ThreadLocal<>();

	private CurrentUser() {
	}

	public static Long id() {
		return ID.get();
	}

	public static void set(long id) {
		ID.set(id);
	}

	public static void clear() {
		ID.remove();
	}

}
