package com.project.assistant.understanding;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.project.assistant.understanding.PromptBuilder.KnownCompany;
import com.project.assistant.understanding.Understanding.AmountItem;
import com.project.assistant.understanding.Understanding.CompanyItem;
import com.project.assistant.understanding.Understanding.EventItem;
import com.project.assistant.understanding.Understanding.TaskItem;

/** 추출 결과(할 일·일정·거래처·금액)의 저장과 조회. 거래처는 표기가 달라도 같은 행으로 통합한다. */
@Component
public class ExtractionStore {

	public record TaskRow(long id, String title, LocalDate due, boolean done, String note, String origin,
			String evidence, Long sourceDocumentId) {
	}

	public record EventRow(long id, String title, OffsetDateTime start, OffsetDateTime end, boolean allDay,
			String location, String note, String origin, String evidence, Long sourceDocumentId) {
	}

	public record EntityRow(long id, String name, String type, Long value, List<String> aliases, String evidence,
			long sourceDocumentId) {
	}

	private final JdbcTemplate jdbc;

	public ExtractionStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** 이 문서에서 AI가 뽑았던 결과를 지운다. 사용자가 직접 만든 항목(origin=manual)은 그대로 둔다. */
	@Transactional
	public void clear(long documentId) {
		jdbc.update("DELETE FROM tasks WHERE source_document_id = ? AND origin = 'ai'", documentId);
		jdbc.update("DELETE FROM events WHERE source_document_id = ? AND origin = 'ai'", documentId);
		jdbc.update("DELETE FROM document_entities WHERE document_id = ?", documentId);
	}

	/** 이전 결과를 지우고 새 결과를 한 번에 저장한다. */
	@Transactional
	public void replace(long documentId, Understanding u, OffsetDateTime now) {
		clear(documentId);
		for (TaskItem t : u.tasks()) {
			jdbc.update("INSERT INTO tasks (title, due, done, origin, evidence, source_document_id, created_at) "
					+ "VALUES (?, ?, FALSE, 'ai', ?, ?, ?)", t.title(), t.due(), t.evidence(), documentId, now);
		}
		for (EventItem e : u.events()) {
			jdbc.update("INSERT INTO events (title, start_at, end_at, all_day, location, origin, evidence, "
					+ "source_document_id, created_at) VALUES (?, ?, ?, ?, ?, 'ai', ?, ?, ?)", e.title(), e.start(),
					e.end(), e.allDay(), e.location(), e.evidence(), documentId, now);
		}
		for (CompanyItem c : u.companies()) {
			long entityId = resolveCompany(c, now);
			link(documentId, entityId, c.evidence());
		}
		for (AmountItem a : u.amounts()) {
			long entityId = resolveAmount(a.value(), now);
			link(documentId, entityId, a.evidence());
		}
	}

	/** 대표 이름 또는 별칭의 정규화 키로 기존 거래처를 찾고, 없으면 새로 만든다. 문서에 적힌 다른 표기는 별칭으로 쌓는다. */
	private long resolveCompany(CompanyItem c, OffsetDateTime now) {
		String nameKey = NameNormalizer.key(c.name());
		String mentionKey = NameNormalizer.key(c.mention());
		Optional<Long> found = findCompany(nameKey);
		if (found.isEmpty() && !mentionKey.isEmpty()) {
			found = findCompany(mentionKey);
		}
		long id;
		boolean created = false;
		if (found.isPresent()) {
			id = found.get();
		}
		else {
			// 처음 보는 거래처: 모델이 name 칸에 담당자 이름을 넣는 일이 있어, 문서에 적힌 회사 표기를 대표 이름으로 쓴다.
			String canonicalName = mentionKey.isEmpty() ? c.name() : c.mention();
			String canonicalKey = mentionKey.isEmpty() ? nameKey : mentionKey;
			id = jdbc.queryForObject("INSERT INTO entities (type, name, key, created_at) VALUES ('company', ?, ?, ?) "
					+ "RETURNING id", Long.class, canonicalName, canonicalKey, now);
			created = true;
		}
		String canonical = jdbc.queryForObject("SELECT name FROM entities WHERE id = ?", String.class, id);
		for (String alias : created ? List.of(c.mention()) : List.of(c.name(), c.mention())) {
			String key = NameNormalizer.key(alias);
			if (!key.isEmpty() && !alias.equals(canonical)) {
				jdbc.update("INSERT INTO entity_aliases (entity_id, alias, key) VALUES (?, ?, ?) "
						+ "ON CONFLICT (key) DO NOTHING", id, alias.strip(), key);
			}
		}
		return id;
	}

	private Optional<Long> findCompany(String key) {
		if (key.isEmpty()) {
			return Optional.empty();
		}
		List<Long> ids = jdbc.queryForList("SELECT id FROM entities WHERE type = 'company' AND key = ? "
				+ "UNION SELECT entity_id FROM entity_aliases WHERE key = ?", Long.class, key, key);
		return ids.stream().findFirst();
	}

	private long resolveAmount(long value, OffsetDateTime now) {
		return jdbc.queryForObject("INSERT INTO entities (type, name, key, value, created_at) "
				+ "VALUES ('amount', ?, ?, ?, ?) ON CONFLICT (type, key) DO UPDATE SET key = EXCLUDED.key RETURNING id",
				Long.class, String.format("%,d원", value), Long.toString(value), value, now);
	}

	private void link(long documentId, long entityId, String evidence) {
		jdbc.update("INSERT INTO document_entities (document_id, entity_id, evidence) VALUES (?, ?, ?) "
				+ "ON CONFLICT (document_id, entity_id) DO NOTHING", documentId, entityId, evidence);
	}

	/** 모델에 알려 줄 기존 거래처(대표 이름과 다른 표기). 최근 것부터. */
	public List<KnownCompany> knownCompanies(int limit) {
		Map<Long, KnownCompany> map = new LinkedHashMap<>();
		Map<Long, List<String>> aliases = new LinkedHashMap<>();
		jdbc.query("SELECT id, name FROM entities WHERE type = 'company' ORDER BY id DESC LIMIT ?", rs -> {
			aliases.put(rs.getLong(1), new ArrayList<>());
			map.put(rs.getLong(1), new KnownCompany(rs.getString(2), aliases.get(rs.getLong(1))));
		}, limit);
		for (Long id : map.keySet()) {
			aliases.get(id).addAll(jdbc.queryForList("SELECT alias FROM entity_aliases WHERE entity_id = ? ORDER BY id",
					String.class, id));
		}
		return new ArrayList<>(map.values());
	}

	public List<TaskRow> tasks(long documentId) {
		return jdbc.query("SELECT id, title, due, done, note, origin, evidence, source_document_id FROM tasks "
				+ "WHERE source_document_id = ? ORDER BY id", (rs, i) -> new TaskRow(rs.getLong("id"),
						rs.getString("title"), rs.getObject("due", LocalDate.class), rs.getBoolean("done"),
						rs.getString("note"), rs.getString("origin"), rs.getString("evidence"),
						rs.getObject("source_document_id", Long.class)),
				documentId);
	}

	public List<EventRow> events(long documentId) {
		return jdbc.query("SELECT id, title, start_at, end_at, all_day, location, note, origin, evidence, "
				+ "source_document_id FROM events WHERE source_document_id = ? ORDER BY start_at, id",
				(rs, i) -> new EventRow(rs.getLong("id"), rs.getString("title"), odt(rs.getTimestamp("start_at")),
						odt(rs.getTimestamp("end_at")), rs.getBoolean("all_day"), rs.getString("location"),
						rs.getString("note"), rs.getString("origin"), rs.getString("evidence"),
						rs.getObject("source_document_id", Long.class)),
				documentId);
	}

	public List<EntityRow> entities(long documentId) {
		List<EntityRow> rows = jdbc.query("SELECT e.id, e.name, e.type, e.value, de.evidence FROM document_entities de "
				+ "JOIN entities e ON e.id = de.entity_id WHERE de.document_id = ? ORDER BY e.type, e.id",
				(rs, i) -> new EntityRow(rs.getLong("id"), rs.getString("name"), rs.getString("type"),
						rs.getObject("value", Long.class), List.of(), rs.getString("evidence"), documentId),
				documentId);
		List<EntityRow> result = new ArrayList<>();
		for (EntityRow row : rows) {
			List<String> aliases = jdbc.queryForList("SELECT alias FROM entity_aliases WHERE entity_id = ? ORDER BY id",
					String.class, row.id());
			result.add(new EntityRow(row.id(), row.name(), row.type(), row.value(), aliases, row.evidence(),
					row.sourceDocumentId()));
		}
		return result;
	}

	private static OffsetDateTime odt(Timestamp ts) {
		return ts == null ? null : ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
	}

}
