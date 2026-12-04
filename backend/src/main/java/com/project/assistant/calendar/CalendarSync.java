package com.project.assistant.calendar;

import java.time.OffsetDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.project.assistant.approval.ApprovalService;
import com.project.assistant.common.ApiException;
import com.project.assistant.schedule.EventRow;
import com.project.assistant.schedule.ScheduleStore;

/** 수동 동기화. 구글의 변경을 가져온 뒤, 앱의 변경마다 구글 쓰기를 승인함에 올린다(자율 단계를 따른다). */
@Service
public class CalendarSync {

	private static final int FIRST_SYNC_DAYS = 30;

	private static final Logger log = LoggerFactory.getLogger(CalendarSync.class);

	public record Result(int imported, int exportedOrPending, int skippedDuplicates, int removed) {
	}

	private record Imported(int imported, int skipped, int removed) {
	}

	private record Known(long id, String origin, boolean deleted) {
	}

	private final CalendarGateway gateway;

	private final CalendarAccount account;

	private final CalendarWriter writer;

	private final ApprovalService approvals;

	private final ScheduleStore store;

	private final JdbcTemplate jdbc;

	private final TransactionTemplate transaction;

	public CalendarSync(CalendarGateway gateway, CalendarAccount account, CalendarWriter writer,
			ApprovalService approvals, ScheduleStore store, JdbcTemplate jdbc, TransactionTemplate transaction) {
		this.gateway = gateway;
		this.account = account;
		this.writer = writer;
		this.approvals = approvals;
		this.store = store;
		this.jdbc = jdbc;
		this.transaction = transaction;
	}

	public synchronized Result sync() {
		CalendarGateway.Changes changes;
		try {
			String access = account.accessToken();
			changes = gateway.changes(access, account.syncToken(),
					OffsetDateTime.now().minusDays(FIRST_SYNC_DAYS));
		}
		catch (CalendarException ex) {
			throw account.failed(ex);
		}
		Imported imported = transaction.execute(status -> apply(changes.items()));
		int exported = export();
		account.synced(changes.syncToken());
		return new Result(imported.imported(), exported, imported.skipped(), imported.removed());
	}

	private Imported apply(List<CalendarGateway.Remote> items) {
		int imported = 0;
		int skipped = 0;
		int removed = 0;
		for (CalendarGateway.Remote item : items) {
			Known known = known(item.id());
			CalendarGateway.Body body = item.body();
			if (known == null) {
				if (item.cancelled()) {
					continue;
				}
				// 앱이 쓰려던(또는 썼던) 일정은 새로 만들지 않는다.
				if (writtenByApp(item.id())) {
					skipped++;
					continue;
				}
				long id = store.insertEvent(body.title(), body.start(), body.end(), body.allDay(), body.location(),
						body.note(), "google");
				jdbc.update("UPDATE events SET google_event_id = ? WHERE id = ?", item.id(), id);
				imported++;
			}
			else if (known.origin().equals("google")) {
				if (item.cancelled()) {
					jdbc.update("DELETE FROM events WHERE id = ?", known.id());
					removed++;
				}
				else if (changed(known.id(), body)) {
					store.updateEvent(known.id(), body.title(), body.start(), body.end(), body.allDay(),
							body.location(), body.note());
					imported++;
				}
				else {
					skipped++;
				}
			}
			else if (item.cancelled()) {
				// 구글에서 지운 앱 일정: 일정은 남기고 연결만 끊는다. 다시 고치기 전에는 올리지 않는다.
				store.dropPendingWrites(known.id());
				jdbc.update("UPDATE events SET google_event_id = NULL, dirty = FALSE WHERE id = ?", known.id());
				removed++;
			}
			else {
				skipped++;
			}
		}
		return new Imported(imported, skipped, removed);
	}

	private int export() {
		int count = 0;
		for (EventRow event : store.eventsToExport()) {
			String op = event.deleted() ? "DELETE" : event.googleEventId() == null ? "CREATE" : "UPDATE";
			// 같은 일정의 대기 항목은 하나만. 대기 항목은 승인할 때의 내용을 쓰므로 그대로 두면 된다.
			if (event.pendingWrite()) {
				continue;
			}
			String level = approvals.autonomy().get("googleCalendarWrite");
			long itemId = approvals.createCalendar(event.id(), op, event.googleEventId(), level);
			count++;
			if (!level.equals("APPROVAL")) {
				try {
					approvals.autoApprove(itemId, level);
				}
				catch (ApiException ex) {
					// 실패한 쓰기는 승인함에 대기로 남는다.
					log.warn("구글 캘린더 자동 쓰기 실패: {}", ex.getMessage());
				}
			}
		}
		return count;
	}

	private Known known(String googleEventId) {
		return jdbc.query("SELECT id, origin, deleted_at FROM events WHERE google_event_id = ?",
				(rs, i) -> new Known(rs.getLong("id"), rs.getString("origin"), rs.getObject("deleted_at") != null),
				googleEventId)
			.stream()
			.findFirst()
			.orElse(null);
	}

	private boolean writtenByApp(String googleEventId) {
		return jdbc.queryForObject("SELECT count(*) FROM calendar_writes WHERE google_event_id = ?", Long.class,
				googleEventId) > 0;
	}

	private boolean changed(long id, CalendarGateway.Body body) {
		EventRow e = store.event(id).orElseThrow();
		return !(e.title().equals(body.title()) && e.start().isEqual(body.start()) && same(e.end(), body.end())
				&& e.allDay() == body.allDay() && java.util.Objects.equals(e.location(), body.location())
				&& java.util.Objects.equals(e.note(), body.note()));
	}

	private static boolean same(OffsetDateTime a, OffsetDateTime b) {
		return a == null || b == null ? a == b : a.isEqual(b);
	}

}
