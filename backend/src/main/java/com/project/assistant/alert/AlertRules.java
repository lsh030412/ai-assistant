package com.project.assistant.alert;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.project.assistant.common.Zones;
import com.project.assistant.schedule.EventRow;
import com.project.assistant.schedule.TaskRow;

/** 무엇이 알림에 오르는지와 우선순위 점수(계약의 표). 저장소를 보지 않는 순수 규칙이다. */
public final class AlertRules {

	static final int CONFLICT_DAYS = 7;

	static final int UNANSWERED_HOURS = 24;

	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M/d");

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("M/d HH:mm");

	/** 답장이 필요한데 확정한 초안이 없는 메일 */
	public record Mail(long documentId, String title, OffsetDateTime receivedAt) {
	}

	public record Candidate(String key, String kind, String title, String detail, int priority, String targetType,
			long targetId, Long documentId) {
	}

	private AlertRules() {
	}

	public static List<Candidate> evaluate(List<TaskRow> tasks, List<EventRow> events, List<Mail> mails,
			OffsetDateTime now) {
		List<Candidate> result = new ArrayList<>();
		deadlines(tasks, now.atZoneSameInstant(Zones.KST).toLocalDate(), result);
		conflicts(events, now, result);
		unanswered(mails, now, result);
		return result;
	}

	private static void deadlines(List<TaskRow> tasks, LocalDate today, List<Candidate> result) {
		for (TaskRow task : tasks) {
			if (task.done() || task.due() == null || task.due().isAfter(today.plusDays(1))) {
				continue;
			}
			long late = ChronoUnit.DAYS.between(task.due(), today);
			int priority = late > 0 ? (int) Math.min(120, 100 + late) : late == 0 ? 90 : 70;
			String when = late > 0 ? late + "일 지남" : late == 0 ? "오늘" : "내일";
			result.add(new Candidate("DEADLINE:" + task.id(), "DEADLINE", task.title(),
					"마감 " + DAY.format(task.due()) + " (" + when + ")", priority, "task", task.id(),
					task.sourceDocumentId()));
		}
	}

	/** 겹치는 구간이 지금부터 7일 안에 있는 일정 쌍. 맞닿기만 하는 것은 겹침이 아니다. */
	private static void conflicts(List<EventRow> events, OffsetDateTime now, List<Candidate> result) {
		LocalDate tomorrow = now.atZoneSameInstant(Zones.KST).toLocalDate().plusDays(1);
		OffsetDateTime limit = now.plus(Duration.ofDays(CONFLICT_DAYS));
		List<EventRow> timed = events.stream()
			.filter(e -> !e.allDay() && !e.deleted() && e.effectiveEnd().isAfter(now))
			.sorted(Comparator.<EventRow, java.time.Instant>comparing(e -> e.start().toInstant())
				.thenComparingLong(EventRow::id))
			.toList();
		for (int i = 0; i < timed.size(); i++) {
			EventRow first = timed.get(i);
			for (int j = i + 1; j < timed.size(); j++) {
				EventRow second = timed.get(j);
				OffsetDateTime from = second.start();
				OffsetDateTime to = first.effectiveEnd().isBefore(second.effectiveEnd()) ? first.effectiveEnd()
						: second.effectiveEnd();
				if (!from.isBefore(to) || !to.isAfter(now) || !from.isBefore(limit)) {
					continue;
				}
				int priority = from.atZoneSameInstant(Zones.KST).toLocalDate().isAfter(tomorrow) ? 60 : 85;
				result.add(new Candidate(
						"EVENT_CONFLICT:" + Math.min(first.id(), second.id()) + ":" + Math.max(first.id(), second.id()),
						"EVENT_CONFLICT", first.title() + " / " + second.title(),
						TIME.format(Zones.kst(first.start())) + " " + first.title() + ", "
								+ TIME.format(Zones.kst(second.start())) + " " + second.title(),
						priority, "event", first.id(), first.sourceDocumentId()));
			}
		}
	}

	private static void unanswered(List<Mail> mails, OffsetDateTime now, List<Candidate> result) {
		for (Mail mail : mails) {
			long hours = Duration.between(mail.receivedAt(), now).toHours();
			if (hours < UNANSWERED_HOURS) {
				continue;
			}
			long days = hours / 24;
			result.add(new Candidate("UNANSWERED:" + mail.documentId(), "UNANSWERED", mail.title(),
					"받은 지 " + days + "일", (int) Math.min(80, 50 + days * 5), "document", mail.documentId(),
					mail.documentId()));
		}
	}

}
