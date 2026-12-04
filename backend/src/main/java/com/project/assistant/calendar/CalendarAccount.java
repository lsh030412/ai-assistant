package com.project.assistant.calendar;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;

/** 구글 캘린더 연결 상태. Gmail 연결과 따로 저장한다. 갱신 토큰은 응답과 로그에 넣지 않는다. */
@Component
public class CalendarAccount {

	private static final long STATE_TTL_MS = 10 * 60 * 1000;

	private static final String NOT_CONFIGURED = "구글 캘린더 설정(클라이언트 ID·시크릿, 전용 캘린더 ID)이 없거나 올바르지 않습니다.";

	private static final Logger log = LoggerFactory.getLogger(CalendarAccount.class);

	/** 계약의 IntegrationStatus */
	public record Status(boolean connected, String account, OffsetDateTime lastSyncAt, String message) {
	}

	private record Row(String refreshToken, String syncToken, OffsetDateTime lastSyncAt, String error) {
	}

	private final CalendarGateway gateway;

	private final JdbcTemplate jdbc;

	/** connect에서 만든 값. 한 번만 쓰고 10분 뒤 버린다. */
	private final Map<String, Long> states = new ConcurrentHashMap<>();

	private final SecureRandom random = new SecureRandom();

	public CalendarAccount(CalendarGateway gateway, JdbcTemplate jdbc) {
		this.gateway = gateway;
		this.jdbc = jdbc;
	}

	private boolean usable() {
		return gateway.configured() && gateway.calendarAllowed();
	}

	public Status status() {
		if (!usable()) {
			return new Status(false, null, null, NOT_CONFIGURED);
		}
		Row row = row();
		if (row == null) {
			return new Status(false, null, null, null);
		}
		return new Status(row.refreshToken() != null, null,
				row.lastSyncAt() == null ? null : row.lastSyncAt().atZoneSameInstant(Zones.KST).toOffsetDateTime(),
				row.error());
	}

	public String connectUrl() {
		if (!usable()) {
			throw unavailable(NOT_CONFIGURED);
		}
		long now = System.currentTimeMillis();
		states.values().removeIf(expires -> expires < now);
		byte[] bytes = new byte[24];
		random.nextBytes(bytes);
		String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		states.put(state, now + STATE_TTL_MS);
		return gateway.authUrl(state);
	}

	/** @return 연결에 성공했는지 */
	public boolean callback(String code, String state, String error) {
		Long expires = state == null ? null : states.remove(state);
		if (expires == null || expires < System.currentTimeMillis() || error != null || code == null) {
			return false;
		}
		try {
			CalendarGateway.Tokens tokens = gateway.exchange(code);
			jdbc.update("INSERT INTO calendar_account (id, refresh_token) VALUES (1, ?) "
					+ "ON CONFLICT (id) DO UPDATE SET refresh_token = EXCLUDED.refresh_token, sync_token = NULL, "
					+ "error = NULL", tokens.refreshToken());
			return true;
		}
		catch (CalendarException ex) {
			log.warn("구글 캘린더 연결 실패: {}", ex.getMessage());
			return false;
		}
	}

	/** 연결돼 있지 않으면 409. */
	public String accessToken() throws CalendarException {
		Row row = row();
		if (!usable() || row == null || row.refreshToken() == null) {
			throw notConnected("구글 캘린더가 연결되지 않았습니다.");
		}
		return gateway.accessToken(row.refreshToken());
	}

	String syncToken() {
		Row row = row();
		return row == null ? null : row.syncToken();
	}

	void synced(String syncToken) {
		jdbc.update("UPDATE calendar_account SET sync_token = ?, last_sync_at = ?, error = NULL WHERE id = 1", syncToken,
				OffsetDateTime.now());
	}

	/** 실패를 상태에 남기고 응답용 예외를 만든다. 승인이 거부됐으면 연결을 지운다. */
	ApiException failed(CalendarException ex) {
		if (ex.rejected()) {
			jdbc.update("UPDATE calendar_account SET refresh_token = NULL, error = ? WHERE id = 1", ex.getMessage());
			return notConnected(ex.getMessage());
		}
		jdbc.update("UPDATE calendar_account SET error = ? WHERE id = 1", ex.getMessage());
		return unavailable(ex.getMessage());
	}

	private Row row() {
		return jdbc.query("SELECT refresh_token, sync_token, last_sync_at, error FROM calendar_account WHERE id = 1",
				(rs, i) -> new Row(rs.getString("refresh_token"), rs.getString("sync_token"),
						rs.getObject("last_sync_at", OffsetDateTime.class), rs.getString("error")))
			.stream()
			.findFirst()
			.orElse(null);
	}

	private static ApiException notConnected(String message) {
		return new ApiException(HttpStatus.CONFLICT, "CALENDAR_NOT_CONNECTED", message);
	}

	private static ApiException unavailable(String message) {
		return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "CALENDAR_UNAVAILABLE", message);
	}

}
