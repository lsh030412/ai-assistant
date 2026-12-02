package com.project.assistant.llm;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 검증을 통과한 모델 응답을 저장해, 같은 입력(모델·시스템 지시·사용자 입력)에는 다시 부르지 않는다. */
@Component
public class LlmCache {

	private final JdbcTemplate jdbc;

	public LlmCache(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public static String keyOf(String model, String system, String user) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			for (String part : new String[] { model, system, user }) {
				digest.update(part.getBytes(StandardCharsets.UTF_8));
				digest.update((byte) 0);
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	public Optional<String> find(String key) {
		return jdbc.query("SELECT response FROM llm_cache WHERE cache_key = ?", (rs, i) -> rs.getString(1), key)
			.stream()
			.findFirst();
	}

	public void put(String key, String model, String response) {
		jdbc.update("INSERT INTO llm_cache (cache_key, model, response, created_at) VALUES (?, ?, ?, ?) "
				+ "ON CONFLICT (cache_key) DO NOTHING", key, model, response, OffsetDateTime.now());
	}

}
