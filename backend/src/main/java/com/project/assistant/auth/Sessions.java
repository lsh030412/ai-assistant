package com.project.assistant.auth;

import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.project.assistant.common.ApiException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/** 로그인한 사람은 서버 세션에 번호로 기억한다. */
@Component
public class Sessions {

	private static final String KEY = "userId";

	private final UserService users;

	public Sessions(UserService users) {
		this.users = users;
	}

	public void login(HttpServletRequest request, UserService.User user) {
		request.getSession();
		// 로그인 전에 받은 세션 번호를 그대로 쓰지 않는다.
		request.changeSessionId();
		request.getSession().setAttribute(KEY, user.id());
	}

	public void logout(HttpServletRequest request) {
		HttpSession session = request.getSession(false);
		if (session != null) {
			session.invalidate();
		}
	}

	public Optional<UserService.User> current(HttpServletRequest request) {
		HttpSession session = request.getSession(false);
		return session != null && session.getAttribute(KEY) instanceof Long id ? users.find(id) : Optional.empty();
	}

	public UserService.User require(HttpServletRequest request) {
		return current(request)
			.orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "로그인이 필요합니다."));
	}

}
