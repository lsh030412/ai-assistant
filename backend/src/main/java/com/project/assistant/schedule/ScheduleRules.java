package com.project.assistant.schedule;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.project.assistant.common.Zones;

/** 충돌과 빈 시간 규칙. 시각이 있는 일정만 본다(종일 일정은 뺀다). */
public final class ScheduleRules {

	private static final LocalTime DAY_START = LocalTime.of(9, 0);

	private static final LocalTime DAY_END = LocalTime.of(18, 0);

	private static final int MAX_SLOTS = 10;

	public record Slot(OffsetDateTime start, OffsetDateTime end) {

		public Slot {
			start = Zones.kst(start);
			end = Zones.kst(end);
		}

	}

	private ScheduleRules() {
	}

	/** 맞닿기만 하는 것(앞의 끝 = 뒤의 시작)은 겹침이 아니다. */
	public static List<Long> conflicts(EventRow event, List<EventRow> registered) {
		if (event.allDay() || event.deleted()) {
			return List.of();
		}
		return registered.stream()
			.filter(other -> other.id() != event.id() && !other.allDay()
					&& other.start().isBefore(event.effectiveEnd()) && event.start().isBefore(other.effectiveEnd()))
			.map(EventRow::id)
			.toList();
	}

	/** [from, to) 안의 매일 09:00~18:00에서 minutes 이상 비는 구간. 이른 순 최대 10개. */
	public static List<Slot> freeSlots(List<EventRow> registered, OffsetDateTime from, OffsetDateTime to, int minutes) {
		List<EventRow> busy = registered.stream()
			.filter(e -> !e.allDay())
			.sorted(Comparator.comparing(e -> e.start().toInstant()))
			.toList();
		List<Slot> slots = new ArrayList<>();
		LocalDate last = to.atZoneSameInstant(Zones.KST).toLocalDate();
		for (LocalDate day = from.atZoneSameInstant(Zones.KST).toLocalDate(); !day.isAfter(last)
				&& slots.size() < MAX_SLOTS; day = day.plusDays(1)) {
			OffsetDateTime cursor = later(day.atTime(DAY_START).atZone(Zones.KST).toOffsetDateTime(), from);
			OffsetDateTime close = earlier(day.atTime(DAY_END).atZone(Zones.KST).toOffsetDateTime(), to);
			for (EventRow e : busy) {
				if (!e.effectiveEnd().isAfter(cursor) || !e.start().isBefore(close)) {
					continue;
				}
				add(slots, cursor, e.start(), minutes);
				cursor = later(cursor, e.effectiveEnd());
			}
			add(slots, cursor, close, minutes);
		}
		return slots.size() > MAX_SLOTS ? List.copyOf(slots.subList(0, MAX_SLOTS)) : slots;
	}

	private static void add(List<Slot> slots, OffsetDateTime start, OffsetDateTime end, int minutes) {
		if (!start.plusMinutes(minutes).isAfter(end)) {
			slots.add(new Slot(start, end));
		}
	}

	private static OffsetDateTime later(OffsetDateTime a, OffsetDateTime b) {
		return a.isAfter(b) ? a : b;
	}

	private static OffsetDateTime earlier(OffsetDateTime a, OffsetDateTime b) {
		return a.isBefore(b) ? a : b;
	}

}
