package com.project.assistant.schedule;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import com.project.assistant.common.Zones;

/** 일정 한 건. 시각은 한국 시간(+09:00)이다. */
public record EventRow(long id, String title, OffsetDateTime start, OffsetDateTime end, boolean allDay, String location,
		String note, String origin, String evidence, Long sourceDocumentId, String googleEventId, boolean dirty,
		boolean deleted, boolean pendingWrite, String approvalStatus, Long approvalId, boolean shared) {

	public EventRow(long id, String title, OffsetDateTime start, OffsetDateTime end, boolean allDay, String location,
			String note, String origin, String evidence, Long sourceDocumentId, String googleEventId, boolean dirty,
			boolean deleted, boolean pendingWrite, String approvalStatus, Long approvalId) {
		this(id, title, start, end, allDay, location, note, origin, evidence, sourceDocumentId, googleEventId, dirty,
				deleted, pendingWrite, approvalStatus, approvalId, true);
	}

	/** 목록·충돌·내보내기의 대상. AI가 뽑은 것은 승인돼야 한다. */
	public boolean registered() {
		return !deleted && (!origin.equals("ai")
				|| "APPROVED".equals(approvalStatus) || "EDITED".equals(approvalStatus));
	}

	public String syncState() {
		if (origin.equals("google")) {
			return "IMPORTED";
		}
		if (pendingWrite || (googleEventId != null && dirty)) {
			return "PENDING_EXPORT";
		}
		return googleEventId != null ? "SYNCED" : "LOCAL_ONLY";
	}

	/** 겹침 계산에 쓰는 끝. 시각 일정에 끝이 없으면 1시간, 종일 일정은 마지막 날의 다음 날 0시. */
	public OffsetDateTime effectiveEnd() {
		if (allDay) {
			LocalDate last = (end == null ? start : end).atZoneSameInstant(Zones.KST).toLocalDate();
			return last.plusDays(1).atStartOfDay(Zones.KST).toOffsetDateTime();
		}
		return end == null ? start.plusHours(1) : end;
	}

}
