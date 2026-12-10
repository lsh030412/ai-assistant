package com.project.assistant.schedule;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;

/** 사용자가 직접 다루는 일정·할 일. 입력은 승인함을 거치지 않는다. 구글 반영은 부른 쪽이 저장 뒤에 한다. */
@Service
public class ScheduleService {

	private static final int MIN_SLOT = 15;

	private static final int MAX_SLOT = 480;

	private static final int MAX_RANGE_DAYS = 31;

	/** shared를 비우면 만들 때는 본인 일정, 고칠 때는 그대로다. */
	public record EventInput(String title, OffsetDateTime start, OffsetDateTime end, Boolean allDay, String location,
			String note, Boolean shared) {

		public EventInput(String title, OffsetDateTime start, OffsetDateTime end, Boolean allDay, String location,
				String note) {
			this(title, start, end, allDay, location, note, null);
		}

	}

	public record TaskInput(String title, LocalDate due, Boolean done, String note) {
	}

	private final ScheduleStore store;

	private final TaskOwners owners;

	public ScheduleService(ScheduleStore store, TaskOwners owners) {
		this.owners = owners;
		this.store = store;
	}

	/** [from, to)와 겹치는 등록된 일정. 값이 없으면 그쪽은 제한하지 않는다. */
	public List<EventRow> events(String from, String to) {
		OffsetDateTime start = time(from, "from");
		OffsetDateTime end = time(to, "to");
		return store.registeredEvents()
			.stream()
			.filter(e -> start == null || e.effectiveEnd().isAfter(start))
			.filter(e -> end == null || e.start().isBefore(end))
			.toList();
	}

	@Transactional
	public EventRow create(EventInput input) {
		EventInput e = valid(input);
		long id = store.insertEvent(e.title(), e.start(), e.end(), e.allDay(), e.location(), e.note(), "manual");
		store.markDirect(id);
		owners.claimEvent(id, Boolean.TRUE.equals(e.shared()));
		return event(id);
	}

	@Transactional
	public EventRow update(long id, EventInput input) {
		editable(id);
		EventInput e = valid(input);
		store.updateEvent(id, e.title(), e.start(), e.end(), e.allDay(), e.location(), e.note());
		if (e.shared() != null) {
			owners.share(id, e.shared());
		}
		store.markDirect(id);
		return event(id);
	}

	@Transactional
	public void delete(long id) {
		editable(id);
		store.dropPendingWrites(id);
		store.markDeleted(id);
		store.markDirect(id);
	}

	public List<TaskRow> tasks(Boolean done) {
		var hidden = owners.hidden();
		return store.registeredTasks()
			.stream()
			.filter(t -> !hidden.contains(t.id()) && (done == null || t.done() == done))
			.toList();
	}

	@Transactional
	public TaskRow createTask(TaskInput input) {
		TaskInput t = valid(input);
		long id = store.insertTask(t.title(), t.due(), t.done(), t.note());
		owners.claim(id);
		return task(id);
	}

	@Transactional
	public TaskRow updateTask(long id, TaskInput input) {
		editableTask(id);
		TaskInput t = valid(input);
		store.updateTask(id, t.title(), t.due(), t.done(), t.note());
		return task(id);
	}

	@Transactional
	public void deleteTask(long id) {
		editableTask(id);
		store.markTaskDeleted(id);
	}

	/** 기본 범위는 지금부터 7일. */
	public List<ScheduleRules.Slot> freeSlots(Integer minutes, OffsetDateTime from, OffsetDateTime to) {
		if (minutes == null || minutes < MIN_SLOT || minutes > MAX_SLOT) {
			throw invalid("minutes는 " + MIN_SLOT + "에서 " + MAX_SLOT + " 사이여야 합니다.");
		}
		OffsetDateTime start = from != null ? from : OffsetDateTime.now(Zones.KST).withSecond(0).withNano(0);
		OffsetDateTime end = to != null ? to : start.plusDays(7);
		if (!end.isAfter(start) || Duration.between(start, end).toDays() > MAX_RANGE_DAYS) {
			throw invalid("기간은 끝이 시작보다 뒤이고 " + MAX_RANGE_DAYS + "일 이내여야 합니다.");
		}
		return ScheduleRules.freeSlots(store.registeredEvents(), start, end, minutes);
	}

	public static OffsetDateTime time(String value, String field) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return OffsetDateTime.parse(value);
		}
		catch (DateTimeParseException ex) {
			throw invalid(field + "는 2026-12-15T14:00:00+09:00 형식이어야 합니다.");
		}
	}

	/** 제목과 시각 검증. 승인함의 수정 후 승인과 같은 규칙이다. */
	public static EventInput valid(EventInput e) {
		if (e == null || e.title() == null || e.title().isBlank()) {
			throw invalid("title 값이 필요합니다.");
		}
		if (e.start() == null || (e.end() != null && e.end().isBefore(e.start()))) {
			throw invalid("시작 시각이 필요하고 끝 시각은 시작보다 앞설 수 없습니다.");
		}
		return new EventInput(e.title().strip(), e.start(), e.end(), Boolean.TRUE.equals(e.allDay()),
				blankToNull(e.location()), blankToNull(e.note()), e.shared());
	}

	private static TaskInput valid(TaskInput t) {
		if (t == null || t.title() == null || t.title().isBlank()) {
			throw invalid("title 값이 필요합니다.");
		}
		return new TaskInput(t.title().strip(), t.due(), Boolean.TRUE.equals(t.done()), blankToNull(t.note()));
	}

	private void editable(long id) {
		EventRow row = store.event(id).filter(e -> !e.deleted()).orElseThrow(() -> notFound("일정을 찾을 수 없습니다."));
		if (row.origin().equals("google")) {
			throw new ApiException(HttpStatus.CONFLICT, "READ_ONLY", "구글에서 가져온 일정은 앱에서 바꿀 수 없습니다.");
		}
		if (!row.registered()) {
			throw conflict("승인 대기이거나 거절한 일정입니다. 승인함에서 처리해 주세요.");
		}
	}

	private void editableTask(long id) {
		TaskRow row = store.task(id)
			.filter(t -> !t.deleted() && !owners.hidden().contains(id))
			.orElseThrow(() -> notFound("할 일을 찾을 수 없습니다."));
		if (!row.registered()) {
			throw conflict("승인 대기이거나 거절한 할 일입니다. 승인함에서 처리해 주세요.");
		}
	}

	private EventRow event(long id) {
		return store.event(id).orElseThrow();
	}

	private TaskRow task(long id) {
		return store.task(id).orElseThrow();
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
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
