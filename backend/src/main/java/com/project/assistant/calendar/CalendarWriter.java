package com.project.assistant.calendar;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.project.assistant.common.ApiException;
import com.project.assistant.schedule.EventRow;
import com.project.assistant.schedule.ScheduleStore;

/**
 * 승인된 구글 쓰기를 실행하고 되돌린다. 승인함(ApprovalService)만 부른다.
 * 구글 호출이 실패하면 예외를 던져 부른 쪽의 트랜잭션이 통째로 취소된다.
 */
@Component
public class CalendarWriter {

	/** @param previous 되돌릴 때 복원할 구글의 이전 내용. CREATE에는 없다. */
	public record Done(CalendarGateway.Body previous) {
	}

	public record Write(long id, long eventId, String op, String googleEventId) {
	}

	private final CalendarGateway gateway;

	private final CalendarAccount account;

	private final ScheduleStore store;

	private final JdbcTemplate jdbc;

	public CalendarWriter(CalendarGateway gateway, CalendarAccount account, ScheduleStore store, JdbcTemplate jdbc) {
		this.gateway = gateway;
		this.account = account;
		this.store = store;
		this.jdbc = jdbc;
	}

	/** 쓸 내용을 기록한다. 새 일정의 구글 id는 여기서 정해 두어 같은 쓰기를 두 번 해도 하나만 생긴다. */
	public long plan(long eventId, String op, String googleEventId) {
		String id = googleEventId != null ? googleEventId : UUID.randomUUID().toString().replace("-", "");
		return jdbc.queryForObject("INSERT INTO calendar_writes (event_id, op, google_event_id, created_at) "
				+ "VALUES (?, ?, ?, ?) RETURNING id", Long.class, eventId, op, id, OffsetDateTime.now());
	}

	public Write write(long writeId) {
		return jdbc.queryForObject("SELECT id, event_id, op, google_event_id FROM calendar_writes WHERE id = ?",
				(rs, i) -> new Write(rs.getLong("id"), rs.getLong("event_id"), rs.getString("op"),
						rs.getString("google_event_id")),
				writeId);
	}

	public EventRow event(long writeId) {
		return store.event(write(writeId).eventId()).orElseThrow();
	}

	/** 지금 일정 내용을 구글에 쓴다. */
	public Done apply(long writeId) {
		Write write = write(writeId);
		EventRow event = store.event(write.eventId()).orElseThrow();
		try {
			String access = account.accessToken();
			CalendarGateway.Body previous = null;
			switch (write.op()) {
				case "CREATE" -> gateway.insert(access, write.googleEventId(), body(event));
				case "UPDATE" -> {
					previous = gateway.get(access, write.googleEventId());
					gateway.insert(access, write.googleEventId(), body(event));
				}
				default -> {
					previous = gateway.get(access, write.googleEventId());
					gateway.delete(access, write.googleEventId());
				}
			}
			link(event.id(), write.op().equals("DELETE") ? null : write.googleEventId());
			return new Done(previous);
		}
		catch (CalendarException ex) {
			throw error(ex);
		}
	}

	/** 거절: 일정을 다시 고치기 전에는 올리지 않는다. */
	public void reject(long writeId) {
		jdbc.update("UPDATE events SET dirty = FALSE WHERE id = ?", write(writeId).eventId());
	}

	/** 구글을 그 쓰기 전으로 돌린다. 앱의 일정 내용은 바꾸지 않는다. */
	public void undo(long writeId, CalendarGateway.Body previous) {
		Write write = write(writeId);
		try {
			String access = account.accessToken();
			if (write.op().equals("CREATE") || previous == null) {
				if (!write.op().equals("DELETE")) {
					gateway.delete(access, write.googleEventId());
					link(write.eventId(), null);
				}
			}
			else {
				gateway.insert(access, write.googleEventId(), previous);
				link(write.eventId(), write.googleEventId());
			}
		}
		catch (CalendarException ex) {
			throw error(ex);
		}
	}

	private void link(long eventId, String googleEventId) {
		jdbc.update("UPDATE events SET google_event_id = ?, dirty = FALSE WHERE id = ?", googleEventId, eventId);
	}

	private static CalendarGateway.Body body(EventRow e) {
		return new CalendarGateway.Body(e.title(), e.start(), e.end(), e.allDay(), e.location(), e.note());
	}

	private static ApiException error(CalendarException ex) {
		return new ApiException(HttpStatus.BAD_GATEWAY, "CALENDAR_ERROR", ex.getMessage());
	}

}
