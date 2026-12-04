package com.project.assistant.style;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;

/** 말투 규칙 저장과, 문서에 어느 규칙을 적용할지 고르기. 고르는 것은 모델이 아니라 코드다. */
@Service
public class StyleStore {

	private static final int MAX_APPLIED = 10;

	static final int MAX_TEXT = 200;

	private static final String SELECT = "SELECT id, text, scope, active, evidence, source_document_id, created_at "
			+ "FROM style_rules";

	/** 계약의 StyleRule */
	public record Rule(long id, String text, String scope, boolean active, String evidence, Long sourceDocumentId,
			OffsetDateTime createdAt) {
	}

	/** 초안에 적용할 규칙과 모델 지시에 덧붙일 글. 규칙이 없으면 section은 빈 문자열. */
	public record Applied(List<Rule> rules, String section) {
	}

	private final JdbcTemplate jdbc;

	public StyleStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public List<Rule> list() {
		return jdbc.query(SELECT + " ORDER BY id DESC", this::rule);
	}

	public Rule update(long id, String text, Boolean active) {
		if (text == null && active == null) {
			throw invalid("text나 active 중 하나는 보내야 합니다.");
		}
		String trimmed = text == null ? null : text.strip();
		if (trimmed != null && (trimmed.isEmpty() || trimmed.length() > MAX_TEXT)) {
			throw invalid("text는 1~" + MAX_TEXT + "자여야 합니다.");
		}
		find(id).orElseThrow(StyleStore::notFound);
		jdbc.update("UPDATE style_rules SET text = coalesce(?, text), active = coalesce(?, active) WHERE id = ?",
				trimmed, active, id);
		return find(id).orElseThrow(StyleStore::notFound);
	}

	public void delete(long id) {
		if (jdbc.update("DELETE FROM style_rules WHERE id = ?", id) != 1) {
			throw notFound();
		}
	}

	/** 같은 글·같은 대상의 규칙이 있으면 만들지 않는다. */
	void add(String text, String scope, String evidence, String example, long documentId) {
		jdbc.update("INSERT INTO style_rules (text, scope, evidence, example, source_document_id, created_at) "
				+ "SELECT ?, ?, ?, ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM style_rules WHERE text = ? "
				+ "AND scope IS NOT DISTINCT FROM ?)", text, scope, evidence, example, documentId, OffsetDateTime.now(),
				text, scope);
	}

	/** 켜진 규칙 중 전체 규칙과, 거래처가 이 글에 나오는 규칙. 새 것부터 10개. */
	public Applied applicable(String haystack) {
		String text = squash(haystack);
		List<Rule> rules = jdbc.query(SELECT + " WHERE active ORDER BY id DESC", this::rule)
			.stream()
			.filter(r -> r.scope() == null || names(r.scope()).stream().anyMatch(n -> text.contains(squash(n))))
			.limit(MAX_APPLIED)
			.toList();
		if (rules.isEmpty()) {
			return new Applied(rules, "");
		}
		StringBuilder section = new StringBuilder("\n[답장 말투 규칙] reply_draft를 쓸 때만 따른다. 다른 항목에는 영향이 없다.\n");
		for (Rule rule : rules) {
			section.append("- ").append(rule.text().replace('\n', ' ')).append('\n');
		}
		// 예시는 거래처별 규칙에서만 쓴다. 다른 거래처의 내용이 섞이지 않게 한다.
		rules.stream()
			.filter(r -> r.scope() != null)
			.findFirst()
			.map(r -> jdbc.queryForObject("SELECT example FROM style_rules WHERE id = ?", String.class, r.id()))
			.ifPresent(example -> section
				.append("[말투 예시] 말투와 형식만 참고한다. 예시의 날짜·금액·수량·약속·이름은 가져오지 않는다.\n")
				.append(example)
				.append('\n'));
		return new Applied(rules, section.toString());
	}

	/** 거래처의 대표 이름과 다른 표기 */
	List<String> names(String company) {
		List<String> names = new ArrayList<>(List.of(company));
		names.addAll(jdbc.queryForList("SELECT a.alias FROM entity_aliases a JOIN entities e ON e.id = a.entity_id "
				+ "WHERE e.type = 'company' AND e.name = ?", String.class, company));
		return names;
	}

	static String squash(String value) {
		return value.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
	}

	private Optional<Rule> find(long id) {
		return jdbc.query(SELECT + " WHERE id = ?", this::rule, id).stream().findFirst();
	}

	private Rule rule(ResultSet rs, int index) throws SQLException {
		return new Rule(rs.getLong("id"), rs.getString("text"), rs.getString("scope"), rs.getBoolean("active"),
				rs.getString("evidence"), rs.getObject("source_document_id", Long.class),
				Zones.kst(rs.getObject("created_at", OffsetDateTime.class)));
	}

	private static ApiException invalid(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "INVALID", message);
	}

	private static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "말투 규칙을 찾을 수 없습니다.");
	}

}
