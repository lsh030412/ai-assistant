package com.project.assistant.alert;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.project.assistant.schedule.EventRow;
import com.project.assistant.schedule.TaskRow;

class AlertRulesTests {

	private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-04T09:00:00+09:00");

	private static TaskRow task(long id, String due, boolean done) {
		return new TaskRow(id, "할 일 " + id, due == null ? null : LocalDate.parse(due), done, null, "manual", null, null,
				false, null, null);
	}

	private static EventRow event(long id, String start, String end) {
		return new EventRow(id, "일정 " + id, OffsetDateTime.parse(start),
				end == null ? null : OffsetDateTime.parse(end), false, null, null, "manual", null, null, null, false,
				false, false, null, null);
	}

	private static List<AlertRules.Candidate> evaluate(List<TaskRow> tasks, List<EventRow> events,
			List<AlertRules.Mail> mails) {
		return AlertRules.evaluate(tasks, events, mails, NOW);
	}

	@Test
	void deadlinesAreOverdueTodayAndTomorrowOnly() {
		List<AlertRules.Candidate> found = evaluate(List.of(task(1, "2026-12-01", false), task(2, "2026-12-04", false),
				task(3, "2026-12-05", false), task(4, "2026-12-06", false), task(5, "2026-12-04", true),
				task(6, null, false)), List.of(), List.of());

		assertThat(found).extracting(AlertRules.Candidate::targetId).containsExactly(1L, 2L, 3L);
		assertThat(found).extracting(AlertRules.Candidate::priority).containsExactly(103, 90, 70);
		assertThat(found.get(0).detail()).isEqualTo("마감 12/1 (3일 지남)");
	}

	@Test
	void conflictsAreOverlappingPairsWithinSevenDays() {
		List<AlertRules.Candidate> found = evaluate(List.of(), List.of(
				event(1, "2026-12-05T14:00:00+09:00", "2026-12-05T15:00:00+09:00"),
				event(2, "2026-12-05T14:30:00+09:00", null),
				// 맞닿기만 함
				event(3, "2026-12-08T10:00:00+09:00", "2026-12-08T11:00:00+09:00"),
				event(4, "2026-12-08T11:00:00+09:00", null),
				// 7일 밖
				event(5, "2026-12-20T10:00:00+09:00", null), event(6, "2026-12-20T10:00:00+09:00", null),
				// 이미 지난 것
				event(7, "2026-12-03T10:00:00+09:00", null), event(8, "2026-12-03T10:00:00+09:00", null),
				event(9, "2026-12-10T10:00:00+09:00", null), event(10, "2026-12-10T10:00:00+09:00", null)), List.of());

		assertThat(found).extracting(AlertRules.Candidate::key)
			.containsExactly("EVENT_CONFLICT:1:2", "EVENT_CONFLICT:9:10");
		assertThat(found).extracting(AlertRules.Candidate::priority).containsExactly(85, 60);
		assertThat(found.get(0).detail()).isEqualTo("12/5 14:00 일정 1, 12/5 14:30 일정 2");
	}

	@Test
	void mailsAreUnansweredAfterADay() {
		List<AlertRules.Candidate> found = evaluate(List.of(), List.of(),
				List.of(new AlertRules.Mail(1, "방금", NOW.minusHours(23)),
						new AlertRules.Mail(2, "하루", NOW.minusHours(25)),
						new AlertRules.Mail(3, "오래", NOW.minusDays(30))));

		assertThat(found).extracting(AlertRules.Candidate::targetId).containsExactly(2L, 3L);
		assertThat(found).extracting(AlertRules.Candidate::priority).containsExactly(55, 80);
	}

}
