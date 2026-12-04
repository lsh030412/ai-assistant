package com.project.assistant.llm;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.project.assistant.common.ApiException;

/** 모델 모드(cloud, local, auto). 다음 호출부터 적용된다. */
@Service
public class ModelSettings {

	private static final List<String> MODES = List.of("cloud", "local", "auto");

	private final JdbcTemplate jdbc;

	public ModelSettings(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public String mode() {
		return jdbc.queryForObject("SELECT mode FROM model_settings", String.class);
	}

	public void update(String mode) {
		if (mode == null || !MODES.contains(mode)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID", "mode는 " + String.join(", ", MODES) + " 중 하나여야 합니다.");
		}
		jdbc.update("UPDATE model_settings SET mode = ?", mode);
	}

}
