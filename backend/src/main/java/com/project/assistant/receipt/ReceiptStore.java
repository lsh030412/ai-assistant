package com.project.assistant.receipt;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.project.assistant.common.Zones;
import com.project.assistant.document.Warning;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 영수증 저장과 검증. 경고는 저장하지 않고 읽을 때마다 현재 값으로 계산한다. */
@Component
public class ReceiptStore {

	public record Row(long id, long sourceDocumentId, String status, ReceiptData data) {
	}

	private static final String SELECT = "SELECT id, source_document_id, status, vendor, receipt_date, total, items FROM receipts";

	private final JdbcTemplate jdbc;

	private final JsonMapper json;

	public ReceiptStore(JdbcTemplate jdbc, JsonMapper json) {
		this.jdbc = jdbc;
		this.json = json;
	}

	/** 문서의 AI 결과를 저장한다. 사용자가 고친 영수증은 덮어쓰지 않는다. */
	public void save(long documentId, ReceiptData data) {
		clear(documentId);
		if (data == null) {
			return;
		}
		jdbc.update("INSERT INTO receipts (source_document_id, status, vendor, receipt_date, total, items, created_at) "
				+ "VALUES (?, 'PENDING', ?, ?, ?, ?, ?) ON CONFLICT (source_document_id) DO NOTHING", documentId,
				data.vendor(), data.date(), data.total(), json.writeValueAsString(data.items()), OffsetDateTime.now());
	}

	public void clear(long documentId) {
		jdbc.update("DELETE FROM receipts WHERE source_document_id = ? AND edited = FALSE", documentId);
	}

	public List<Row> list() {
		return jdbc.query(SELECT + " ORDER BY id DESC", this::map);
	}

	public Optional<Row> find(long id) {
		return jdbc.query(SELECT + " WHERE id = ?", this::map, id).stream().findFirst();
	}

	public Optional<Long> idByDocument(long documentId) {
		return jdbc.queryForList("SELECT id FROM receipts WHERE source_document_id = ?", Long.class, documentId)
			.stream()
			.findFirst();
	}

	/** PENDING 영수증의 필드를 통째로 바꾼다. 바꾸지 못했으면 false. */
	public boolean update(long id, ReceiptData data) {
		return jdbc.update("UPDATE receipts SET vendor = ?, receipt_date = ?, total = ?, items = ?, edited = TRUE "
				+ "WHERE id = ? AND status = 'PENDING'", data.vendor(), data.date(), data.total(),
				json.writeValueAsString(data.items()), id) == 1;
	}

	private Row map(ResultSet rs, int index) throws SQLException {
		long total = rs.getLong("total");
		Long totalOrNull = rs.wasNull() ? null : total;
		List<ReceiptData.Item> items = json.readValue(rs.getString("items"), new TypeReference<List<ReceiptData.Item>>() {
		});
		return new Row(rs.getLong("id"), rs.getLong("source_document_id"), rs.getString("status"),
				new ReceiptData(rs.getString("vendor"), rs.getObject("receipt_date", LocalDate.class), totalOrNull,
						items));
	}

	/** 사람이 보낸 값으로 받아들일 수 있는지: 품목 이름은 있어야 하고 금액과 수량은 0 이상. */
	public static boolean acceptable(Long total, List<ReceiptData.Item> items) {
		return !negative(total) && items.stream()
			.allMatch(i -> i != null && i.name() != null && !i.name().isBlank() && !negative(i.quantity())
					&& !negative(i.price()));
	}

	private static boolean negative(Long value) {
		return value != null && value < 0;
	}

	/** 계약의 Receipt.warnings 규칙 */
	public static List<Warning> validate(ReceiptData data) {
		List<Warning> warnings = new ArrayList<>();
		if (data.vendor() == null || data.vendor().isBlank()) {
			warnings.add(new Warning("vendor", "상호를 읽지 못했습니다."));
		}
		if (data.date() == null) {
			warnings.add(new Warning("date", "날짜를 읽지 못했거나 형식이 올바르지 않습니다."));
		}
		else if (data.date().isAfter(LocalDate.now(Zones.KST))) {
			warnings.add(new Warning("date", "날짜가 오늘 이후입니다."));
		}
		if (data.total() == null) {
			warnings.add(new Warning("total", "합계를 읽지 못했습니다."));
		}
		List<ReceiptData.Item> items = data.items();
		if (items.isEmpty()) {
			warnings.add(new Warning("items", "품목을 읽지 못했습니다."));
		}
		else if (items.stream().anyMatch(i -> i.quantity() == null || i.price() == null)) {
			warnings.add(new Warning("items", "수량이나 단가를 읽지 못한 품목이 있습니다."));
		}
		else if (data.total() != null) {
			long sum = items.stream().mapToLong(i -> i.quantity() * i.price()).sum();
			if (Math.abs(sum - data.total()) > 1) {
				warnings.add(new Warning("total", String.format("품목 합 %,d원이 합계 %,d원과 다릅니다.", sum, data.total())));
			}
		}
		return warnings;
	}

}
