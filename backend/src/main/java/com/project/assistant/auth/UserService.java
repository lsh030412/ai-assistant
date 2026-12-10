package com.project.assistant.auth;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.project.assistant.common.ApiException;

/** 직원 계정. 첫 계정은 관리자이고, 그다음 계정은 관리자만 만든다. */
@Service
public class UserService {

	private static final Pattern LOGIN_ID = Pattern.compile("[a-z0-9_.-]{3,30}");

	private static final RowMapper<User> USER = (rs, i) -> new User(rs.getLong("id"), rs.getString("login_id"),
			rs.getString("name"), rs.getBoolean("admin"));

	public record User(long id, String loginId, String name, boolean admin) {
	}

	private final JdbcTemplate jdbc;

	public UserService(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public boolean empty() {
		return jdbc.queryForObject("SELECT count(*) FROM users", Long.class) == 0;
	}

	public List<User> list() {
		return jdbc.query("SELECT * FROM users ORDER BY name, id", USER);
	}

	public Optional<User> find(long id) {
		return jdbc.query("SELECT * FROM users WHERE id = ?", USER, id).stream().findFirst();
	}

	/** 아이디와 비밀번호가 맞으면 그 사람. 어느 쪽이 틀렸는지는 알려 주지 않는다. */
	public User authenticate(String loginId, String password) {
		if (loginId != null && password != null) {
			List<String> hash = jdbc.queryForList("SELECT password_hash FROM users WHERE login_id = ?", String.class,
					loginId.strip());
			if (!hash.isEmpty() && Passwords.matches(password, hash.get(0))) {
				return jdbc.queryForObject("SELECT * FROM users WHERE login_id = ?", USER, loginId.strip());
			}
		}
		throw new ApiException(HttpStatus.UNAUTHORIZED, "BAD_LOGIN", "아이디 또는 비밀번호가 맞지 않습니다.");
	}

	/** 첫 계정. 이미 계정이 있으면 거절한다. */
	@Transactional
	public synchronized User createFirst(String loginId, String name, String password) {
		if (!empty()) {
			throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "이미 계정이 있습니다. 로그인해 주세요.");
		}
		return create(loginId, name, password, true);
	}

	/** 새 계정은 전체 채팅방에 들어간다. */
	@Transactional
	public User create(String loginId, String name, String password, boolean admin) {
		String id = loginId == null ? "" : loginId.strip();
		String displayName = name == null ? "" : name.strip();
		if (!LOGIN_ID.matcher(id).matches()) {
			throw invalid("아이디는 영문 소문자, 숫자, _ . - 로 3~30자입니다.");
		}
		// 대화를 글로 옮길 때 [이름] 표기를 쓰므로 대괄호와 줄바꿈은 받지 않는다.
		if (displayName.isEmpty() || displayName.length() > 30 || displayName.matches("(?s).*[\\[\\]\\r\\n].*")) {
			throw invalid("이름은 1~30자이고 대괄호를 쓸 수 없습니다.");
		}
		if (password == null || password.length() < 8 || password.length() > 100) {
			throw invalid("비밀번호는 8자 이상이어야 합니다.");
		}
		long userId;
		try {
			userId = jdbc.queryForObject(
					"INSERT INTO users (login_id, name, password_hash, admin) VALUES (?, ?, ?, ?) RETURNING id", Long.class,
					id, displayName, Passwords.hash(password), admin);
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "이미 있는 아이디입니다.");
		}
		jdbc.update("INSERT INTO chat_members (room_id, user_id) SELECT id, ? FROM chat_rooms WHERE kind = 'ALL'", userId);
		return new User(userId, id, displayName, admin);
	}

	private static ApiException invalid(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "INVALID", message);
	}

}
