package com.project.assistant.understanding;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import com.project.assistant.document.Warning;
import com.project.assistant.receipt.ReceiptData;

/** 모델 출력을 검증해 얻은 결과. 여기에 들어 있는 항목은 모두 규칙 검증과 근거 확인을 통과한 것이다. */
public record Understanding(String category, float confidence, String summary, List<TaskItem> tasks,
		List<EventItem> events, List<CompanyItem> companies, List<AmountItem> amounts, List<Warning> warnings,
		boolean needsReply, String replyDraft, ReceiptData receipt) {

	public record TaskItem(String title, LocalDate due, String evidence) {
	}

	public record EventItem(String title, OffsetDateTime start, OffsetDateTime end, boolean allDay, String location,
			String evidence) {
	}

	/** name은 대표 이름, mention은 문서에 적힌 표기 */
	public record CompanyItem(String name, String mention, String evidence) {
	}

	public record AmountItem(long value, String evidence) {
	}

}
