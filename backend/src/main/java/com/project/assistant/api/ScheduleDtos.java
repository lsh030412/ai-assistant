package com.project.assistant.api;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import com.project.assistant.common.Zones;
import com.project.assistant.schedule.EventRow;
import com.project.assistant.schedule.ScheduleRules;
import com.project.assistant.schedule.TaskRow;

/** 계약의 Task·Event. 일정 시각은 한국 시간(+09:00)이다. */
public final class ScheduleDtos {

	public record TaskDto(long id, String title, LocalDate due, boolean done, String note, String origin,
			String evidence, Long sourceDocumentId, String approvalStatus, Long approvalId) {
	}

	public record EventDto(long id, String title, OffsetDateTime start, OffsetDateTime end, boolean allDay,
			String location, String note, String origin, String evidence, Long sourceDocumentId, String googleEventId,
			String syncState, String approvalStatus, Long approvalId, List<Long> conflicts, boolean shared) {

		public EventDto {
			start = Zones.kst(start);
			end = Zones.kst(end);
		}

	}

	private ScheduleDtos() {
	}

	public static TaskDto task(TaskRow t) {
		return new TaskDto(t.id(), t.title(), t.due(), t.done(), t.note(), t.origin(), t.evidence(),
				t.sourceDocumentId(), t.approvalStatus(), t.approvalId());
	}

	/** @param registered 충돌을 따질 등록된 일정 전체 */
	public static EventDto event(EventRow e, List<EventRow> registered) {
		return new EventDto(e.id(), e.title(), e.start(), e.end(), e.allDay(), e.location(), e.note(), e.origin(),
				e.evidence(), e.sourceDocumentId(), e.googleEventId(), e.syncState(), e.approvalStatus(),
				e.approvalId(), ScheduleRules.conflicts(e, registered), e.shared());
	}

}
