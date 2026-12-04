package com.project.assistant.calendar;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.project.assistant.approval.ApprovalService;
import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;
import com.project.assistant.schedule.EventRow;
import com.project.assistant.schedule.ScheduleStore;

/**
 * 앱 → 구글: 사람이 직접 바꿨거나 승인한 일정은 저장 직후에 쓴다({@link #push}).
 * 수동 동기화: 구글의 변경을 가져온 뒤, 남은 앱의 변경을 쓴다. 직접 바꾼 것이 아니면(.ics) 자율 단계를 따른다.
 */
@Service
public class CalendarSync {

	private static final int FIRST_SYNC_DAYS = 30;

	private static final Logger log = LoggerFactory.getLogger(CalendarSync.class);

	public record Result(int imported, int exportedOrPending, int skippedDuplicates, int removed) {
	}

	private record Imported(int imported, int skipped, int removed) {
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

	/**
	 * 사람이 직접 바꿨거나 승인한 일정 하나를 구글에 바로 쓴다. 일정을 저장한 트랜잭션이 끝난 뒤에 부른다.
	 * 연결이 없거나 실패해도 저장은 그대로이고, 다음 동기화 때 다시 쓴다.
	 */
	public synchronized void push(long eventId) {
		try {
			if (!account.status().connected() || !store.isDirect(eventId)) {
				return;
			}
			// 이전에 올려 둔 대기 항목은 지금 내용으로 대신한다.
			store.dropPendingWrites(eventId);
			store.eventsToExport()
				.stream()
				.filter(e -> e.id() == eventId)
				.findFirst()
				.ifPresent(this::writeNow);
		}
		catch (RuntimeException ex) {
			log.warn("구글 캘린더 바로 쓰기 실패: {}", ex.getMessage());
		}
	}

	/** 승인 없이 쓰고 이력에 남긴다(되돌릴 수 있다). 실패하면 대기 항목을 남기지 않아 다음 동기화 때 다시 쓴다. */
	private void writeNow(EventRow event) {
		long itemId = approvals.createCalendar(event.id(), op(event), event.googleEventId(), "NOTIFY");
		try {
			approvals.autoApprove(itemId, "NOTIFY");
		}
		catch (ApiException ex) {
			store.dropPendingWrites(event.id());
			log.warn("구글 캘린더 바로 쓰기 실패: {}", ex.getMessage());
		}
	}

	private static String op(EventRow event) {
		return event.deleted() ? "DELETE" : event.googleEventId() == null ? "CREATE" : "UPDATE";
	}

	private Imported apply(List<CalendarGateway.Remote> items) {
		int imported = 0;
		int skipped = 0;
		int removed = 0;
		for (CalendarGateway.Remote item : items) {
			Long id = known(item.id());
			CalendarGateway.Body body = item.body();
			if (id == null) {
				if (item.cancelled()) {
					continue;
				}
				// 앱이 쓰려던(또는 썼던) 일정은 새로 만들지 않는다.
				if (writtenByApp(item.id())) {
					skipped++;
					continue;
				}
				long created = store.insertEvent(body.title(), body.start(), body.end(), body.allDay(),
						body.location(), body.note(), "google");
				jdbc.update("UPDATE events SET google_event_id = ? WHERE id = ?", item.id(), created);
				imported++;
				continue;
			}
			EventRow event = store.event(id).orElseThrow();
			if (event.origin().equals("google")) {
				if (item.cancelled()) {
					jdbc.update("DELETE FROM events WHERE id = ?", id);
					removed++;
				}
				else if (changed(event, body)) {
					update(id, body);
					imported++;
				}
				else {
					skipped++;
				}
				continue;
			}
			// 앱이 만든 일정. 아직 구글에 보내지 않은 앱의 변경(승인 대기 포함)이 있으면 앱 것을 남긴다.
			boolean unsent = event.dirty() || event.pendingWrite();
			if (event.deleted()) {
				if (item.cancelled()) {
					store.dropPendingWrites(id);
					jdbc.update("UPDATE events SET google_event_id = NULL, dirty = FALSE WHERE id = ?", id);
				}
				else {
					skipped++;
				}
			}
			else if (item.cancelled()) {
				store.dropPendingWrites(id);
				if (unsent) {
					// 구글에서는 지워졌지만 앱에서 고쳤다: 일정을 남기고 새로 올릴 것으로 둔다.
					jdbc.update("UPDATE events SET google_event_id = NULL, dirty = TRUE WHERE id = ?", id);
					skipped++;
				}
				else {
					// 행은 남긴다(승인 이력).
					jdbc.update("UPDATE events SET google_event_id = NULL, dirty = FALSE, deleted_at = ? WHERE id = ?",
							OffsetDateTime.now(), id);
					removed++;
				}
			}
			else if (!unsent && changed(asGoogleHasIt(event), body)) {
				update(id, body);
				imported++;
			}
			else {
				skipped++;
			}
		}
		return new Imported(imported, skipped, removed);
	}

	/** 구글의 값을 받아 적는다. 앱이 만든 일정도 다시 올릴 것이 아니므로 dirty를 끈다. */
	private void update(long id, CalendarGateway.Body body) {
		store.updateEvent(id, body.title(), body.start(), body.end(), body.allDay(), body.location(), body.note());
		jdbc.update("UPDATE events SET dirty = FALSE WHERE id = ?", id);
	}

	private int export() {
		int count = 0;
		for (EventRow event : store.eventsToExport()) {
			// 같은 일정의 대기 항목은 하나만. 대기 항목은 승인할 때의 내용을 쓰므로 그대로 두면 된다.
			if (event.pendingWrite()) {
				continue;
			}
			if (store.isDirect(event.id())) {
				writeNow(event);
				count++;
				continue;
			}
			String level = approvals.autonomy().get("googleCalendarWrite");
			long itemId = approvals.createCalendar(event.id(), op(event), event.googleEventId(), level);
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

	private Long known(String googleEventId) {
		return jdbc.queryForList("SELECT id FROM events WHERE google_event_id = ?", Long.class, googleEventId)
			.stream()
			.findFirst()
			.orElse(null);
	}

	private boolean writtenByApp(String googleEventId) {
		return jdbc.queryForObject("SELECT count(*) FROM calendar_writes WHERE google_event_id = ?", Long.class,
				googleEventId) > 0;
	}

	private static CalendarGateway.Body stored(EventRow e) {
		return new CalendarGateway.Body(e.title(), e.start(), e.end(), e.allDay(), e.location(), e.note());
	}

	/**
	 * 앱 일정을 구글에 썼을 때 되돌아오는 모양. 이것과 다를 때만 구글에서 고친 것이다.
	 * (구글은 끝 시각이 필요해 없으면 1시간으로 쓰고, 종일 일정은 날짜만 남는다.)
	 */
	private static CalendarGateway.Body asGoogleHasIt(EventRow e) {
		OffsetDateTime start = e.allDay() ? midnight(e.start()) : e.start();
		OffsetDateTime end;
		if (e.allDay()) {
			end = e.end() != null && midnight(e.end()).isAfter(start) ? midnight(e.end()) : null;
		}
		else {
			end = e.end() == null ? e.start().plusHours(1) : e.end();
		}
		return new CalendarGateway.Body(e.title().strip(), start, end, e.allDay(), text(e.location()), text(e.note()));
	}

	private static OffsetDateTime midnight(OffsetDateTime time) {
		return time.atZoneSameInstant(Zones.KST).toLocalDate().atStartOfDay(Zones.KST).toOffsetDateTime();
	}

	private static String text(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	private static boolean changed(CalendarGateway.Body a, CalendarGateway.Body b) {
		return !(a.title().equals(b.title()) && a.start().isEqual(b.start()) && same(a.end(), b.end())
				&& a.allDay() == b.allDay() && Objects.equals(a.location(), b.location())
				&& Objects.equals(a.note(), b.note()));
	}

	private static boolean changed(EventRow event, CalendarGateway.Body body) {
		return changed(stored(event), body);
	}

	private static boolean same(OffsetDateTime a, OffsetDateTime b) {
		return a == null || b == null ? a == b : a.isEqual(b);
	}

}
