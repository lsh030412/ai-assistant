package com.project.assistant.schedule;

import java.time.LocalDate;

public record TaskRow(long id, String title, LocalDate due, boolean done, String note, String origin, String evidence,
		Long sourceDocumentId, boolean deleted, String approvalStatus, Long approvalId) {

	public boolean registered() {
		return !deleted && (!origin.equals("ai")
				|| "APPROVED".equals(approvalStatus) || "EDITED".equals(approvalStatus));
	}

}
