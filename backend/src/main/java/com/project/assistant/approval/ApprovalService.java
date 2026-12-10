package com.project.assistant.approval;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.project.assistant.schedule.TaskOwners;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.project.assistant.calendar.CalendarGateway;
import com.project.assistant.calendar.CalendarWriter;
import com.project.assistant.common.ApiException;
import com.project.assistant.document.Document;
import com.project.assistant.receipt.ReceiptData;
import com.project.assistant.receipt.ReceiptStore;
import com.project.assistant.schedule.ScheduleStore;

import tools.jackson.databind.json.JsonMapper;

/**
 * 승인함. AI 결과를 사람이 확인(또는 자율 단계에 따라 자동 확인)하고, 모든 처리를 되돌릴 수 있게 남긴다.
 * 저장소(DB) 밖으로 나가는 처리는 calendar 항목(전용 구글 캘린더 쓰기)과, 사람이 누른 답장 보내기({@link #send}) 둘뿐이다.
 */
@Service
public class ApprovalService {

	public static final List<String> TYPES = List.of("draft", "receipt", "task", "event", "category",
			"calendar");

	public static final List<String> STATUSES = List.of("PENDING", "APPROVED", "EDITED", "REJECTED");

	/** 계약의 AutonomySettings 항목 */
	public static final List<String> POLICY_KEYS = List.of("task", "event", "googleCalendarWrite", "draft", "receipt",
			"category");

	private static final Set<String> LEVELS = Set.of("AUTO", "NOTIFY", "APPROVAL");

	public record Item(long id, String type, long refId, Long documentId, String status, String autonomy,
			String bodyFinal, String suggestedCategory, OffsetDateTime createdAt, String sentTo,
			OffsetDateTime sentAt) {
	}

	/** 보낸 메일의 실행 이력. 되돌릴 수 없다. */
	public static final String SENT = "DRAFT_SENT";

	public record Action(long id, String kind, String summary, long approvalId, Long documentId, String autonomy,
			OffsetDateTime at, OffsetDateTime undoneAt) {
	}

	public record TaskEdit(String title, LocalDate due, Boolean done, String note) {
	}

	public record EventEdit(String title, OffsetDateTime start, OffsetDateTime end, Boolean allDay, String location,
			String note) {
	}

	/** 수정 후 승인에 담긴 값. 항목 type에 맞는 것만 쓴다. */
	public record Edit(String bodyFinal, String category, TaskEdit task, EventEdit event, ReceiptData receipt) {
	}

	/** 되돌리기에 필요한 처리 전 값. type에 맞는 칸만 채운다. */
	record Snapshot(TaskEdit task, EventEdit event, ReceiptData receipt, String receiptStatus, Boolean receiptEdited,
			String category, CalendarGateway.Body calendar) {
	}

	private static final String SELECT_ITEM = "SELECT id, type, ref_id, document_id, status, autonomy, body_final, "
			+ "suggested_category, created_at, sent_to, sent_at FROM approval_items";

	private static final String SELECT_ACTION = "SELECT id, kind, summary, approval_id, document_id, autonomy, "
			+ "executed_at, undone_at FROM action_log";

	private final JdbcTemplate jdbc;

	private final JsonMapper json;

	private final ReceiptStore receipts;

	private final float confidenceThreshold;

	private final CalendarWriter calendar;

	private final ScheduleStore store;

	private final TaskOwners owners;

	public ApprovalService(CalendarWriter calendar, ScheduleStore store, JdbcTemplate jdbc, JsonMapper json, ReceiptStore receipts,
			@Value("${app.approval.confidence-threshold:0.7}") float confidenceThreshold, TaskOwners owners) {
		this.owners = owners;
		this.calendar = calendar;
		this.store = store;
		this.jdbc = jdbc;
		this.json = json;
		this.receipts = receipts;
		this.confidenceThreshold = confidenceThreshold;
	}

	// ---------------- 항목 만들기 ----------------

	/** 분석이 끝난 문서의 AI 결과를 승인 항목으로 만든다. 자율 단계가 AUTO·NOTIFY면 바로 승인한다. */
	@Transactional
	public void createFor(Document document) {
		long documentId = document.getId();
		clear(documentId);
		Map<String, String> policy = autonomy();
		for (Long id : jdbc.queryForList(
				"SELECT id FROM tasks WHERE source_document_id = ? AND origin = 'ai' ORDER BY id", Long.class,
				documentId)) {
			create("task", id, documentId, policy.get("task"), null);
		}
		for (Long id : jdbc.queryForList(
				"SELECT id FROM events WHERE source_document_id = ? AND origin = 'ai' ORDER BY id", Long.class,
				documentId)) {
			create("event", id, documentId, policy.get("event"), null);
		}
		if (document.getDraftBody() != null) {
			create("draft", documentId, documentId, policy.get("draft"), null);
		}
		receipts.idByDocument(documentId).ifPresent(id -> {
			ReceiptStore.Row row = receipts.find(id).orElseThrow();
			if (row.status().equals("PENDING")) {
				create("receipt", id, documentId, policy.get("receipt"), null);
			}
		});
		if (document.getCategory() != null && document.getConfidence() != null
				&& document.getConfidence() < confidenceThreshold) {
			create("category", documentId, documentId, policy.get("category"), document.getCategory());
		}
	}

	/** 처리 뒤에 새로 만든 답장 초안 하나를 승인함에 올린다(자율 단계를 따른다). */
	@Transactional
	public void addDraft(long documentId) {
		if (!byDocument(documentId).containsKey("draft:" + documentId)) {
			create("draft", documentId, documentId, autonomy().get("draft"), null);
		}
	}

	/** 동기화가 만든 구글 쓰기를 승인함에 올린다. 문서에 속하지 않는다. */
	@Transactional
	public long createCalendar(long eventId, String op, String googleEventId, String level) {
		long writeId = calendar.plan(eventId, op, googleEventId);
		return jdbc.queryForObject("INSERT INTO approval_items (type, ref_id, status, autonomy, created_at) "
				+ "VALUES ('calendar', ?, 'PENDING', ?, ?) RETURNING id", Long.class, writeId, level,
				OffsetDateTime.now());
	}

	/** 자율 단계(AUTO·NOTIFY)에 따른 승인. 구글 호출이 실패하면 대기로 남는다. */
	@Transactional
	public void autoApprove(long id, String level) {
		apply(find(id), "APPROVED", null, level);
	}

	/** 문서를 다시 처리하거나 실패했을 때 그 문서의 승인 항목과 이력을 지운다. */
	public void clear(long documentId) {
		jdbc.update("DELETE FROM approval_items WHERE document_id = ?", documentId);
	}

	private void create(String type, long refId, long documentId, String level, String suggestedCategory) {
		long id = jdbc.queryForObject(
				"INSERT INTO approval_items (type, ref_id, document_id, status, autonomy, suggested_category, "
						+ "created_at) VALUES (?, ?, ?, 'PENDING', ?, ?, ?) RETURNING id",
				Long.class, type, refId, documentId, level, suggestedCategory, OffsetDateTime.now());
		if (level.equals("APPROVAL")) {
			return;
		}
		// 경고가 있는 영수증은 설정과 관계없이 사람이 확인한다.
		if (type.equals("receipt")
				&& !ReceiptStore.validate(receipts.find(refId).orElseThrow().data()).isEmpty()) {
			return;
		}
		apply(find(id), "APPROVED", null, level);
	}

	// ---------------- 조회 ----------------

	public List<Item> list(String type, String status) {
		if (type != null && !TYPES.contains(type)) {
			throw invalid("type은 " + String.join(", ", TYPES) + " 중 하나여야 합니다.");
		}
		if (status != null && !STATUSES.contains(status)) {
			throw invalid("status는 " + String.join(", ", STATUSES) + " 중 하나여야 합니다.");
		}
		StringBuilder sql = new StringBuilder(SELECT_ITEM).append(" WHERE TRUE");
		List<Object> args = new ArrayList<>();
		if (type != null) {
			sql.append(" AND type = ?");
			args.add(type);
		}
		if (status != null) {
			sql.append(" AND status = ?");
			args.add(status);
		}
		var hidden = owners.hidden();
		var documents = owners.hiddenDocuments();
		var events = owners.hiddenEvents();
		return jdbc.query(sql.append(" ORDER BY id DESC").toString(), this::item, args.toArray())
			.stream()
			.filter(item -> !(item.type().equals("task") && hidden.contains(item.refId())))
			.filter(item -> !(item.type().equals("event") && events.contains(item.refId())))
			.filter(item -> item.documentId() == null || !documents.contains(item.documentId()))
			.toList();
	}

	public Item find(long id) {
		var hidden = owners.hidden();
		var documents = owners.hiddenDocuments();
		var events = owners.hiddenEvents();
		return jdbc.query(SELECT_ITEM + " WHERE id = ?", this::item, id)
			.stream()
			.filter(item -> !(item.type().equals("task") && hidden.contains(item.refId())))
			.filter(item -> !(item.type().equals("event") && events.contains(item.refId())))
			.filter(item -> item.documentId() == null || !documents.contains(item.documentId()))
			.findFirst()
			.orElseThrow(() -> notFound("승인 항목을 찾을 수 없습니다."));
	}

	/** 문서 한 건의 승인 항목. 키는 "type:refId". */
	public Map<String, Item> byDocument(long documentId) {
		Map<String, Item> result = new LinkedHashMap<>();
		for (Item item : jdbc.query(SELECT_ITEM + " WHERE document_id = ?", this::item, documentId)) {
			result.put(item.type() + ":" + item.refId(), item);
		}
		return result;
	}

	public List<Action> actions() {
		var hidden = owners.hidden();
		var others = new java.util.HashSet<Long>();
		var events = owners.hiddenEvents();
		jdbc.query("SELECT id, type, ref_id FROM approval_items WHERE type IN ('task', 'event')", (rs) -> {
			if ((rs.getString("type").equals("task") ? hidden : events).contains(rs.getLong("ref_id"))) {
				others.add(rs.getLong("id"));
			}
		});
		var documents = owners.hiddenDocuments();
		return jdbc.query(SELECT_ACTION + " ORDER BY id DESC", this::action)
			.stream()
			.filter(action -> !others.contains(action.approvalId()))
			.filter(action -> action.documentId() == null || !documents.contains(action.documentId()))
			.toList();
	}

	// ---------------- 처리 ----------------

	@Transactional
	public Item approve(long id) {
		apply(find(id), "APPROVED", null, "APPROVAL");
		return find(id);
	}

	@Transactional
	public Item edit(long id, Edit edit) {
		apply(find(id), "EDITED", edit, "APPROVAL");
		return find(id);
	}

	@Transactional
	public Item reject(long id) {
		apply(find(id), "REJECTED", null, "APPROVAL");
		return find(id);
	}

	/**
	 * 초안을 승인하고 메일로 보낸다. 사람이 누를 때만 부른다(자율 단계는 여기를 지나지 않는다). 상태를 먼저 잠가 두 번
	 * 나가지 않게 하고, deliver가 실패하면 모두 되돌아간다.
	 */
	@Transactional
	public Item send(long id, String body, String to, Runnable deliver) {
		Item item = find(id);
		String draft = jdbc.queryForObject("SELECT draft_body FROM documents WHERE id = ?", String.class,
				item.documentId());
		boolean edited = !body.equals(draft.strip());
		apply(item, edited ? "EDITED" : "APPROVED", edited ? new Edit(body, null, null, null, null) : null, "APPROVAL");
		jdbc.update("UPDATE approval_items SET sent_to = ?, sent_at = ? WHERE id = ?", to, OffsetDateTime.now(), id);
		jdbc.update("UPDATE action_log SET kind = ?, summary = ? WHERE id = "
				+ "(SELECT max(id) FROM action_log WHERE approval_id = ?)", SENT, "메일 보냄(" + to + "): " + title(item), id);
		deliver.run();
		return find(id);
	}

	/** 상태를 먼저 바꿔 잠근 뒤(동시에 두 번 처리되지 않게) 대상에 반영하고 이력을 남긴다. 실패하면 모두 되돌아간다. */
	private void apply(Item item, String status, Edit edit, String autonomy) {
		if (jdbc.update("UPDATE approval_items SET status = ? WHERE id = ? AND status = 'PENDING'", status,
				item.id()) != 1) {
			throw conflict("이미 처리한 항목입니다.");
		}
		Snapshot before = snapshot(item);
		boolean rejected = status.equals("REJECTED");
		switch (item.type()) {
			case "calendar" -> {
				if (edit != null) {
					throw invalid("구글 캘린더 항목은 수정할 수 없습니다. 일정을 고쳐 주세요.");
				}
				if (rejected) {
					calendar.reject(item.refId());
				}
				else {
					before = new Snapshot(null, null, null, null, null, null, calendar.apply(item.refId()).previous());
				}
			}
			case "draft" -> {
				if (!rejected) {
					String body = edit == null
							? jdbc.queryForObject("SELECT draft_body FROM documents WHERE id = ?", String.class,
									item.documentId())
							: required(edit.bodyFinal(), "bodyFinal");
					jdbc.update("UPDATE approval_items SET body_final = ? WHERE id = ?", body, item.id());
				}
			}
			case "task" -> {
				if (edit != null) {
					updateTask(item.refId(), validTask(edit.task()));
				}
			}
			case "event" -> {
				if (edit != null) {
					updateEvent(item.refId(), validEvent(edit.event()));
				}
			}
			case "receipt" -> {
				if (edit != null) {
					updateReceipt(item.refId(), validReceipt(edit.receipt()), true);
				}
				else if (!rejected) {
					registrable(receipts.find(item.refId()).orElseThrow().data());
				}
				jdbc.update("UPDATE receipts SET status = ? WHERE id = ?", rejected ? "REJECTED" : "REGISTERED",
						item.refId());
			}
			case "category" -> {
				if (edit != null) {
					if (edit.category() == null || !Document.CATEGORIES.contains(edit.category())) {
						throw invalid("category가 올바르지 않습니다.");
					}
					jdbc.update("UPDATE documents SET category = ? WHERE id = ?", edit.category(), item.documentId());
				}
			}
			default -> throw new IllegalStateException(item.type());
		}
		jdbc.update(
				"INSERT INTO action_log (kind, summary, approval_id, document_id, autonomy, undo_payload, executed_at) "
						+ "VALUES (?, ?, ?, ?, ?, ?, ?)",
				kind(item.type(), rejected), summary(item, status), item.id(), item.documentId(), autonomy,
				json.writeValueAsString(before), OffsetDateTime.now());
	}

	@Transactional
	public Action undo(long actionId) {
		Action action = jdbc.query(SELECT_ACTION + " WHERE id = ?", this::action, actionId)
			.stream()
			.findFirst()
			.orElseThrow(() -> notFound("실행 이력을 찾을 수 없습니다."));
		if (action.kind().equals(SENT)) {
			throw conflict("보낸 메일은 되돌릴 수 없습니다.");
		}
		if (jdbc.update("UPDATE action_log SET undone_at = ? WHERE id = ? AND undone_at IS NULL", OffsetDateTime.now(),
				actionId) != 1) {
			throw conflict("이미 되돌린 실행입니다.");
		}
		Item item = find(action.approvalId());
		checkUndoable(item, actionId);
		Snapshot before = json.readValue(
				jdbc.queryForObject("SELECT undo_payload FROM action_log WHERE id = ?", String.class, actionId),
				Snapshot.class);
		switch (item.type()) {
			case "task" -> updateTask(item.refId(), before.task());
			case "event" -> updateEvent(item.refId(), before.event());
			case "receipt" -> {
				updateReceipt(item.refId(), before.receipt(), before.receiptEdited());
				jdbc.update("UPDATE receipts SET status = ? WHERE id = ?", before.receiptStatus(), item.refId());
			}
			case "category" -> jdbc.update("UPDATE documents SET category = ? WHERE id = ?", before.category(),
					item.documentId());
			case "calendar" -> {
				// 거절을 되돌릴 때는 구글에 쓴 것이 없다.
				if (!action.kind().equals("CALENDAR_REJECTED")) {
					calendar.undo(item.refId(), before.calendar());
				}
			}
			default -> {
				// 초안은 아래에서 bodyFinal을 비우는 것으로 끝난다.
			}
		}
		jdbc.update("UPDATE approval_items SET status = 'PENDING', body_final = NULL WHERE id = ?", item.id());
		return jdbc.query(SELECT_ACTION + " WHERE id = ?", this::action, actionId).get(0);
	}

	/** 지운 항목, 구글에 올라가 있는 일정, 뒤에 다른 구글 쓰기가 있는 항목은 되돌리지 않는다. */
	private void checkUndoable(Item item, long actionId) {
		if (item.type().equals("task") || item.type().equals("event")) {
			String table = item.type().equals("task") ? "tasks" : "events";
			if (count("SELECT count(*) FROM " + table + " WHERE id = ? AND deleted_at IS NOT NULL", item.refId()) > 0) {
				throw conflict("삭제한 항목은 되돌릴 수 없습니다.");
			}
		}
		if (item.type().equals("event")) {
			if (count("SELECT count(*) FROM events WHERE id = ? AND google_event_id IS NOT NULL", item.refId()) > 0) {
				throw conflict("구글 캘린더에 올린 일정입니다. 구글 쓰기를 먼저 되돌려 주세요.");
			}
			store.dropPendingWrites(item.refId());
		}
		if (item.type().equals("calendar")) {
			long eventId = calendar.write(item.refId()).eventId();
			if (count("SELECT count(*) FROM action_log l JOIN approval_items a ON a.id = l.approval_id "
					+ "JOIN calendar_writes w ON a.type = 'calendar' AND w.id = a.ref_id "
					+ "WHERE w.event_id = ? AND l.id > ? AND l.undone_at IS NULL AND l.kind = 'EVENT_GOOGLE_WRITE'",
					eventId, actionId) > 0) {
				throw conflict("나중에 한 구글 쓰기를 먼저 되돌려 주세요.");
			}
			// 같은 일정의 대기 항목은 하나만 둔다.
			store.dropPendingWrites(eventId);
		}
	}

	private long count(String sql, Object... args) {
		return jdbc.queryForObject(sql, Long.class, args);
	}

	// ---------------- 자율 단계 ----------------

	/** 모든 항목의 단계. 저장한 값이 없으면 APPROVAL. */
	public Map<String, String> autonomy() {
		Map<String, String> result = new LinkedHashMap<>();
		POLICY_KEYS.forEach(key -> result.put(key, "APPROVAL"));
		jdbc.query("SELECT action_type, level FROM autonomy_policy", rs -> {
			result.replace(rs.getString(1), rs.getString(2));
		});
		return result;
	}

	/** 보낸 항목만 바꾼다. */
	@Transactional
	public Map<String, String> updateAutonomy(Map<String, String> changes) {
		changes.forEach((key, level) -> {
			if (!POLICY_KEYS.contains(key) || level == null || !LEVELS.contains(level)) {
				throw invalid("자율 단계 설정이 올바르지 않습니다.");
			}
			jdbc.update("INSERT INTO autonomy_policy (action_type, level) VALUES (?, ?) "
					+ "ON CONFLICT (action_type) DO UPDATE SET level = EXCLUDED.level", key, level);
		});
		return autonomy();
	}

	// ---------------- 대상 읽기·쓰기 ----------------

	private Snapshot snapshot(Item item) {
		return switch (item.type()) {
			case "task" -> new Snapshot(task(item.refId()), null, null, null, null, null, null);
			case "event" -> new Snapshot(null, event(item.refId()), null, null, null, null, null);
			case "receipt" -> {
				ReceiptStore.Row row = receipts.find(item.refId()).orElseThrow();
				Boolean edited = jdbc.queryForObject("SELECT edited FROM receipts WHERE id = ?", Boolean.class,
						item.refId());
				yield new Snapshot(null, null, row.data(), row.status(), edited, null, null);
			}
			case "category" -> new Snapshot(null, null, null, null, null, jdbc
				.queryForObject("SELECT category FROM documents WHERE id = ?", String.class, item.documentId()), null);
			default -> new Snapshot(null, null, null, null, null, null, null);
		};
	}

	private TaskEdit task(long id) {
		return jdbc.queryForObject("SELECT title, due, done, note FROM tasks WHERE id = ?",
				(rs, i) -> new TaskEdit(rs.getString("title"), rs.getObject("due", LocalDate.class),
						rs.getBoolean("done"), rs.getString("note")),
				id);
	}

	private EventEdit event(long id) {
		return jdbc.queryForObject(
				"SELECT title, start_at, end_at, all_day, location, note FROM events WHERE id = ?",
				(rs, i) -> new EventEdit(rs.getString("title"), rs.getObject("start_at", OffsetDateTime.class),
						rs.getObject("end_at", OffsetDateTime.class), rs.getBoolean("all_day"),
						rs.getString("location"), rs.getString("note")),
				id);
	}

	private void updateTask(long id, TaskEdit t) {
		jdbc.update("UPDATE tasks SET title = ?, due = ?, done = ?, note = ? WHERE id = ?", t.title(), t.due(),
				Boolean.TRUE.equals(t.done()), t.note(), id);
	}

	private void updateEvent(long id, EventEdit e) {
		store.updateEvent(id, e.title(), e.start(), e.end(), Boolean.TRUE.equals(e.allDay()), e.location(), e.note());
	}

	private void updateReceipt(long id, ReceiptData d, boolean edited) {
		jdbc.update("UPDATE receipts SET vendor = ?, receipt_date = ?, total = ?, items = ?, edited = ? WHERE id = ?",
				d.vendor(), d.date(), d.total(), json.writeValueAsString(d.items()), edited, id);
	}

	// ---------------- 검증 ----------------

	private static String required(String value, String field) {
		if (value == null || value.isBlank()) {
			throw invalid(field + " 값이 필요합니다.");
		}
		return value.strip();
	}

	private static TaskEdit validTask(TaskEdit t) {
		if (t == null) {
			throw invalid("task 값이 필요합니다.");
		}
		return new TaskEdit(required(t.title(), "title"), t.due(), t.done(), t.note());
	}

	private static EventEdit validEvent(EventEdit e) {
		if (e == null) {
			throw invalid("event 값이 필요합니다.");
		}
		String title = required(e.title(), "title");
		if (e.start() == null || (e.end() != null && e.end().isBefore(e.start()))) {
			throw invalid("시작 시각이 필요하고 끝 시각은 시작보다 앞설 수 없습니다.");
		}
		return new EventEdit(title, e.start(), e.end(), e.allDay(), e.location(), e.note());
	}

	private static ReceiptData validReceipt(ReceiptData d) {
		if (d == null) {
			throw invalid("receipt 값이 필요합니다.");
		}
		List<ReceiptData.Item> items = d.items() == null ? List.of() : d.items();
		if (!ReceiptStore.acceptable(d.total(), items)) {
			throw invalid("품목 이름은 비울 수 없고 금액과 수량은 0 이상이어야 합니다.");
		}
		String vendor = d.vendor() == null || d.vendor().isBlank() ? null : d.vendor().strip();
		ReceiptData result = new ReceiptData(vendor, d.date(), d.total(), items);
		registrable(result);
		return result;
	}

	private static void registrable(ReceiptData data) {
		if (data.date() == null || data.total() == null) {
			throw invalid("날짜와 합계가 있어야 경비로 등록할 수 있습니다.");
		}
	}

	// ---------------- 이력 문구 ----------------

	private static String kind(String type, boolean rejected) {
		if (type.equals("calendar") && !rejected) {
			return "EVENT_GOOGLE_WRITE";
		}
		if (rejected) {
			return type.toUpperCase(java.util.Locale.ROOT) + "_REJECTED";
		}
		return switch (type) {
			case "task" -> "TASK_CREATED";
			case "event" -> "EVENT_CREATED";
			case "draft" -> "DRAFT_APPROVED";
			case "receipt" -> "RECEIPT_REGISTERED";
			default -> "CATEGORY_CONFIRMED";
		};
	}

	private String summary(Item item, String status) {
		String what = switch (item.type()) {
			case "task" -> "할 일";
			case "event" -> "일정";
			case "draft" -> "답장 초안";
			case "receipt" -> "영수증";
			case "calendar" -> "구글 캘린더 " + switch (calendar.write(item.refId()).op()) {
				case "CREATE" -> "일정 추가";
				case "UPDATE" -> "일정 수정";
				default -> "일정 삭제";
			};
			default -> "분류";
		};
		String verb = switch (status) {
			case "REJECTED" -> "거절";
			case "EDITED" -> "수정 후 승인";
			default -> "승인";
		};
		return what + " " + verb + ": " + title(item);
	}

	/** 목록에 보일 제목 */
	public String title(Item item) {
		String title = switch (item.type()) {
			case "task" -> task(item.refId()).title();
			case "event" -> event(item.refId()).title();
			case "calendar" -> calendar.event(item.refId()).title();
			case "receipt" -> receipts.find(item.refId()).orElseThrow().data().vendor();
			default -> jdbc.queryForObject("SELECT title FROM documents WHERE id = ?", String.class,
					item.documentId());
		};
		return title == null ? "상호 미확인" : title;
	}

	private Item item(ResultSet rs, int index) throws SQLException {
		return new Item(rs.getLong("id"), rs.getString("type"), rs.getLong("ref_id"),
				rs.getObject("document_id", Long.class),
				rs.getString("status"), rs.getString("autonomy"), rs.getString("body_final"),
				rs.getString("suggested_category"), rs.getObject("created_at", OffsetDateTime.class),
				rs.getString("sent_to"), rs.getObject("sent_at", OffsetDateTime.class));
	}

	private Action action(ResultSet rs, int index) throws SQLException {
		return new Action(rs.getLong("id"), rs.getString("kind"), rs.getString("summary"), rs.getLong("approval_id"),
				rs.getObject("document_id", Long.class), rs.getString("autonomy"),
				rs.getObject("executed_at", OffsetDateTime.class), rs.getObject("undone_at", OffsetDateTime.class));
	}

	private static ApiException invalid(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "INVALID", message);
	}

	private static ApiException notFound(String message) {
		return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
	}

	private static ApiException conflict(String message) {
		return new ApiException(HttpStatus.CONFLICT, "CONFLICT", message);
	}

}
