package com.project.assistant.memory;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;
import java.util.Map;

import com.project.assistant.schedule.TaskOwners;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 조각과 임베딩의 저장·검색. */
@Repository
public class ChunkStore {

	/** 검색된 조각과 그 문서의 표시 정보 */
	public record Hit(long chunkId, long documentId, String content, String title, String fileType,
			OffsetDateTime receivedAt) {
	}

	private final JdbcTemplate jdbc;

	private final TaskOwners owners;

	public ChunkStore(JdbcTemplate jdbc, TaskOwners owners) {
		this.owners = owners;
		this.jdbc = jdbc;
	}

	/** 처리가 끝났고 원문이 있는데 지금 모델의 조각이 없는 문서 */
	public List<Long> unindexed(String model) {
		return jdbc.queryForList("SELECT d.id FROM documents d WHERE d.status = 'READY' AND d.raw_text ~ '\\S' "
				+ "AND NOT EXISTS (SELECT 1 FROM chunks c WHERE c.document_id = d.id AND c.model = ?) ORDER BY d.id",
				Long.class, model);
	}

	/** 색인할 원문. READY가 아니면 null */
	public String readyText(long documentId) {
		List<String> texts = jdbc.queryForList(
				"SELECT raw_text FROM documents WHERE id = ? AND status = 'READY'", String.class, documentId);
		return texts.isEmpty() ? null : texts.get(0);
	}

	/** 처리가 끝난 모든 문서의 제목과 원문 */
	public Map<Long, String> readyTexts() {
		Map<Long, String> texts = new LinkedHashMap<>();
		jdbc.query("SELECT id, title, raw_text FROM documents WHERE status = 'READY' AND raw_text IS NOT NULL", rs -> {
			texts.put(rs.getLong("id"), rs.getString("title") + "\n" + rs.getString("raw_text"));
		});
		return texts;
	}

	/** 색인하는 동안 문서가 바뀌지 않았을 때만 조각을 바꾼다. 트랜잭션 안에서 부른다. */
	public void replace(long documentId, String sourceText, String model, List<String> contents, List<float[]> vectors) {
		boolean unchanged = !jdbc.queryForList(
				"SELECT id FROM documents WHERE id = ? AND status = 'READY' AND raw_text = ? FOR UPDATE", Long.class,
				documentId, sourceText).isEmpty();
		if (!unchanged) {
			return;
		}
		delete(documentId);
		for (int i = 0; i < contents.size(); i++) {
			jdbc.update("INSERT INTO chunks (document_id, seq, content, model, embedding) VALUES (?, ?, ?, ?, CAST(? AS vector))",
					documentId, i, contents.get(i), model, literal(vectors.get(i)));
		}
	}

	public void delete(long documentId) {
		jdbc.update("DELETE FROM chunks WHERE document_id = ?", documentId);
	}

	/** 질문과 가까운 순서(코사인 거리) */
	public List<Hit> search(float[] query, String model, int limit) {
		// 번호(숫자)만 이어 붙인다.
		String visible = owners.hiddenDocuments()
			.stream()
			.map(id -> " AND d.id <> " + id.longValue())
			.collect(Collectors.joining());
		return jdbc.query("SELECT c.id, c.document_id, c.content, d.title, d.file_type, d.received_at FROM chunks c "
				+ "JOIN documents d ON d.id = c.document_id WHERE d.status = 'READY' AND c.model = ?" + visible + " "
				+ "ORDER BY c.embedding <=> CAST(? AS vector), c.id LIMIT ?",
				(rs, row) -> new Hit(rs.getLong("id"), rs.getLong("document_id"), rs.getString("content"),
						rs.getString("title"), rs.getString("file_type"),
						rs.getObject("received_at", OffsetDateTime.class)),
				model, literal(query), limit);
	}

	private static String literal(float[] vector) {
		StringBuilder text = new StringBuilder("[");
		for (int i = 0; i < vector.length; i++) {
			text.append(i == 0 ? "" : ",").append(vector[i]);
		}
		return text.append(']').toString();
	}

}
