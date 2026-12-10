package com.project.assistant.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.project.assistant.auth.Sessions;
import com.project.assistant.auth.UserService;
import com.project.assistant.common.ApiException;

import jakarta.servlet.http.HttpServletRequest;

/** 계약의 로그인 */
@RestController
public class AuthController {

	public record AuthStatus(boolean required, boolean setupNeeded, UserService.User user) {
	}

	public record Login(String loginId, String password) {
	}

	public record NewUser(String loginId, String name, String password) {
	}

	private final UserService users;

	private final Sessions sessions;

	private final boolean required;

	public AuthController(UserService users, Sessions sessions, @Value("${app.auth.required}") boolean required) {
		this.users = users;
		this.sessions = sessions;
		this.required = required;
	}

	@GetMapping("/api/auth/status")
	public AuthStatus status(HttpServletRequest request) {
		return new AuthStatus(required, users.empty(), sessions.current(request).orElse(null));
	}

	@PostMapping("/api/auth/setup")
	@ResponseStatus(HttpStatus.CREATED)
	public UserService.User setup(@RequestBody NewUser body, HttpServletRequest request) {
		UserService.User user = users.createFirst(body.loginId(), body.name(), body.password());
		sessions.login(request, user);
		return user;
	}

	@PostMapping("/api/auth/login")
	public UserService.User login(@RequestBody Login body, HttpServletRequest request) {
		UserService.User user = users.authenticate(body.loginId(), body.password());
		sessions.login(request, user);
		return user;
	}

	@PostMapping("/api/auth/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void logout(HttpServletRequest request) {
		sessions.logout(request);
	}

	@PostMapping("/api/auth/users")
	@ResponseStatus(HttpStatus.CREATED)
	public UserService.User add(@RequestBody NewUser body, HttpServletRequest request) {
		if (!sessions.require(request).admin()) {
			throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "관리자만 계정을 만들 수 있습니다.");
		}
		return users.create(body.loginId(), body.name(), body.password(), false);
	}

}
