package com.project.assistant.llm;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.project.assistant.common.Zones;

/** 모델·OCR 호출 로그. 보내거나 받은 내용은 남기지 않는다. */
@Service
public class LlmLogStore {

	/** 계약의 LlmCallLog */
	public record Entry(long id, OffsetDateTime at, String model, String modelName, String purpose, boolean masked,
			int maskedCount, boolean success) {
	}

	private final JdbcTemplate jdbc;

	public LlmLogStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public void add(String location, String modelName, String purpose, int maskedCount, boolean success) {
		jdbc.update("INSERT INTO llm_logs (at, location, model_name, purpose, masked_count, success) "
				+ "VALUES (?, ?, ?, ?, ?, ?)", OffsetDateTime.now(), location, modelName, purpose, maskedCount, success);
	}

	public List<Entry> latest() {
		return jdbc.query("SELECT id, at, location, model_name, purpose, masked_count, success FROM llm_logs "
				+ "ORDER BY id DESC LIMIT 200",
				(rs, i) -> new Entry(rs.getLong("id"), Zones.kst(rs.getObject("at", OffsetDateTime.class)),
						rs.getString("location"), rs.getString("model_name"), rs.getString("purpose"),
						rs.getInt("masked_count") > 0, rs.getInt("masked_count"), rs.getBoolean("success")));
	}

	public long count() {
		return jdbc.queryForObject("SELECT count(*) FROM llm_logs", Long.class);
	}

}
