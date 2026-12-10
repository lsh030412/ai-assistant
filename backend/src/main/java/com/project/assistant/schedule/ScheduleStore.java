package com.project.assistant.schedule;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.project.assistant.common.Zones;

/** 일정·할 일의 저장과 조회. 검증은 부르는 쪽({@link ScheduleService}, 승인함)이 한다. */
@Component
public class ScheduleStore {

	private static final String EVENTS = "SELECT e.id, e.title, e.start_at, e.end_at, e.all_day, e.location, e.note, "
			+ "e.origin, e.evidence, e.source_document_id, e.google_event_id, e.dirty, e.deleted_at, e.shared, "
			+ "a.status AS approval_status, a.id AS approval_id, EXISTS (SELECT 1 FROM calendar_writes w "
			+ "JOIN approval_items p ON p.type = 'calendar' AND p.ref_id = w.id "
			+ "WHERE w.event_id = e.id AND p.status = 'PENDING') AS pending_write "
			+ "FROM events e LEFT JOIN approval_items a ON a.type = 'event' AND a.ref_id = e.id";

	private static final String TASKS = "SELECT t.id, t.title, t.due, t.done, t.note, t.origin, t.evidence, "
			+ "t.source_document_id, t.deleted_at, a.status AS approval_status, a.id AS approval_id "
			+ "FROM tasks t LEFT JOIN approval_items a ON a.type = 'task' AND a.ref_id = t.id";

	private final JdbcTemplate jdbc;

	private final TaskOwners owners;

	public ScheduleStore(JdbcTemplate jdbc, TaskOwners owners) {
		this.owners = owners;
		this.jdbc = jdbc;
	}

	// ---------------- 일정 ----------------

	public Optional<EventRow> event(long id) {
		return visible(jdbc.query(EVENTS + " WHERE e.id = ?", this::eventRow, id)).stream().findFirst();
	}

	/** 지우지 않은 것 전부(승인 대기 포함). 문서 상세용. */
	public List<EventRow> eventsOf(long documentId) {
		return visible(jdbc.query(
				EVENTS + " WHERE e.source_document_id = ? AND e.deleted_at IS NULL ORDER BY e.start_at, e.id",
				this::eventRow, documentId));
	}

	/** 등록된 일정. 시작 시각 순. */
	public List<EventRow> registeredEvents() {
		return visible(allRegisteredEvents());
	}

	/** 내 일정과 공유 일정만 남긴다. 내가 없는 대화방에서 나와 공유된 것은 근거 문장과 원문 번호를 뺀다. */
	private List<EventRow> visible(List<EventRow> events) {
		var others = owners.hiddenEvents();
		var documents = owners.hiddenDocuments();
		return events.stream()
			.filter(e -> !others.contains(e.id()))
			.map(e -> e.sourceDocumentId() == null || !documents.contains(e.sourceDocumentId()) ? e
					: new EventRow(e.id(), e.title(), e.start(), e.end(), e.allDay(), e.location(), e.note(),
							e.origin(), null, null, e.googleEventId(), e.dirty(), e.deleted(), e.pendingWrite(),
							e.approvalStatus(), e.approvalId(), e.shared()))
			.toList();
	}

	/** 보는 사람에 따라 빼지 않은 것. 알림 점검처럼 저장하는 곳에서 쓴다. */
	public List<EventRow> allRegisteredEvents() {
		return jdbc.query(EVENTS + " WHERE e.deleted_at IS NULL ORDER BY e.start_at, e.id", this::eventRow)
			.stream()
			.filter(EventRow::registered)
			.toList();
	}

	/** 구글에 반영할 것이 남은 앱 일정(지운 것 포함). */
	public List<EventRow> eventsToExport() {
		return jdbc.query(EVENTS + " WHERE e.dirty AND e.origin <> 'google' ORDER BY e.start_at, e.id", this::eventRow)
			.stream()
			.filter(e -> e.deleted() ? e.googleEventId() != null : e.registered())
			.toList();
	}

	public long insertEvent(String title, OffsetDateTime start, OffsetDateTime end, boolean allDay, String location,
			String note, String origin) {
		return jdbc.queryForObject("INSERT INTO events (title, start_at, end_at, all_day, location, note, origin, "
				+ "dirty, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id", Long.class, title, start, end,
				allDay, location, note, origin, !origin.equals("google"), OffsetDateTime.now());
	}

	public void updateEvent(long id, String title, OffsetDateTime start, OffsetDateTime end, boolean allDay,
			String location, String note) {
		jdbc.update("UPDATE events SET title = ?, start_at = ?, end_at = ?, all_day = ?, location = ?, note = ?, "
				+ "dirty = (origin <> 'google') WHERE id = ?", title, start, end, allDay, location, note, id);
	}

	/** 사람이 직접 바꿨거나 승인한 일정. 구글에 쓸 때 승인을 다시 받지 않는다. */
	public void markDirect(long eventId) {
		jdbc.update("UPDATE events SET direct = TRUE WHERE id = ?", eventId);
	}

	public boolean isDirect(long eventId) {
		return jdbc.queryForObject("SELECT direct FROM events WHERE id = ?", Boolean.class, eventId);
	}

	public void markDeleted(long eventId) {
		jdbc.update("UPDATE events SET deleted_at = ?, dirty = TRUE WHERE id = ?", OffsetDateTime.now(), eventId);
	}

	/** 아직 승인하지 않은 구글 쓰기를 없앤다. 이력이 있는 항목(되돌려서 대기가 된 것)은 거절로 남긴다. */
	public void dropPendingWrites(long eventId) {
		String pending = "SELECT a.id FROM approval_items a JOIN calendar_writes w ON w.id = a.ref_id "
				+ "WHERE a.type = 'calendar' AND a.status = 'PENDING' AND w.event_id = ?";
		for (Long itemId : jdbc.queryForList(pending, Long.class, eventId)) {
			if (jdbc.queryForObject("SELECT count(*) FROM action_log WHERE approval_id = ?", Long.class, itemId) > 0) {
				jdbc.update("UPDATE approval_items SET status = 'REJECTED' WHERE id = ?", itemId);
			}
			else {
				jdbc.update("DELETE FROM approval_items WHERE id = ?", itemId);
			}
		}
	}

	// ---------------- 할 일 ----------------

	public Optional<TaskRow> task(long id) {
		return jdbc.query(TASKS + " WHERE t.id = ?", this::taskRow, id).stream().findFirst();
	}

	public List<TaskRow> tasksOf(long documentId) {
		return jdbc.query(TASKS + " WHERE t.source_document_id = ? AND t.deleted_at IS NULL ORDER BY t.id",
				this::taskRow, documentId);
	}

	/** 등록된 할 일. 마감이 이른 순, 마감 없는 것은 뒤. */
	public List<TaskRow> registeredTasks() {
		return jdbc.query(TASKS + " WHERE t.deleted_at IS NULL ORDER BY t.due NULLS LAST, t.id", this::taskRow)
			.stream()
			.filter(TaskRow::registered)
			.toList();
	}

	public long insertTask(String title, LocalDate due, boolean done, String note) {
		return jdbc.queryForObject("INSERT INTO tasks (title, due, done, note, origin, created_at) "
				+ "VALUES (?, ?, ?, ?, 'manual', ?) RETURNING id", Long.class, title, due, done, note,
				OffsetDateTime.now());
	}

	public void updateTask(long id, String title, LocalDate due, boolean done, String note) {
		jdbc.update("UPDATE tasks SET title = ?, due = ?, done = ?, note = ? WHERE id = ?", title, due, done, note, id);
	}

	public void markTaskDeleted(long id) {
		jdbc.update("UPDATE tasks SET deleted_at = ? WHERE id = ?", OffsetDateTime.now(), id);
	}

	// ---------------- 읽기 ----------------

	private EventRow eventRow(ResultSet rs, int index) throws SQLException {
		return new EventRow(rs.getLong("id"), rs.getString("title"), kst(rs, "start_at"), kst(rs, "end_at"),
				rs.getBoolean("all_day"), rs.getString("location"), rs.getString("note"), rs.getString("origin"),
				rs.getString("evidence"), rs.getObject("source_document_id", Long.class),
				rs.getString("google_event_id"), rs.getBoolean("dirty"), rs.getObject("deleted_at") != null,
				rs.getBoolean("pending_write"), rs.getString("approval_status"),
				rs.getObject("approval_id", Long.class), rs.getBoolean("shared"));
	}

	private TaskRow taskRow(ResultSet rs, int index) throws SQLException {
		return new TaskRow(rs.getLong("id"), rs.getString("title"), rs.getObject("due", LocalDate.class),
				rs.getBoolean("done"), rs.getString("note"), rs.getString("origin"), rs.getString("evidence"),
				rs.getObject("source_document_id", Long.class), rs.getObject("deleted_at") != null,
				rs.getString("approval_status"), rs.getObject("approval_id", Long.class));
	}

	private static OffsetDateTime kst(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.atZoneSameInstant(Zones.KST).toOffsetDateTime();
	}

}
