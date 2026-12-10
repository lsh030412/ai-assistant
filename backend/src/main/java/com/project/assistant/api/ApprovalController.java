package com.project.assistant.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.project.assistant.approval.ApprovalService;
import com.project.assistant.approval.ApprovalService.Action;
import com.project.assistant.approval.ApprovalService.Item;
import com.project.assistant.calendar.CalendarSync;
import com.project.assistant.calendar.CalendarWriter;
import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;
import com.project.assistant.document.Document;
import com.project.assistant.document.DocumentService;
import com.project.assistant.gmail.GmailService;
import com.project.assistant.receipt.ReceiptStore;
import com.project.assistant.schedule.ScheduleStore;
import com.project.assistant.style.StyleLearner;
import com.project.assistant.style.StyleStore;

/** 계약의 approvals 태그와 자율 단계 설정. 밖으로 보내는 경로는 사람이 누르는 답장 보내기 하나다. */
@RestController
public class ApprovalController {

	/** 계약의 ApprovalItem. type에 맞는 칸만 채운다. */
	public record ApprovalDto(long id, String type, String status, String autonomy, Long documentId, String title,
			OffsetDateTime createdAt, String bodyOriginal, String bodyFinal, ReceiptController.ReceiptDto receipt,
			ScheduleDtos.TaskDto task, ScheduleDtos.EventDto event, String calendarOp,
			String suggestedCategory, String category, Float confidence, String evidence,
			List<StyleStore.Rule> appliedStyleRules, String sendTo, Boolean sendReady, OffsetDateTime sentAt) {
	}

	/** 계약의 SendReplyRequest. to는 화면에 보여 준 받는 사람이다. */
	public record SendRequest(String to, String bodyFinal) {
	}

	public record ApprovalList(List<ApprovalDto> items, long total) {
	}

	/** 계약의 ActionLog */
	public record ActionDto(long id, String kind, String summary, OffsetDateTime at, boolean undoable,
			OffsetDateTime undoneAt, long approvalId, Long documentId, String autonomy) {
	}

	public record ActionList(List<ActionDto> items, long total) {
	}

	private final ApprovalService service;

	private final DocumentService documents;

	private final ScheduleStore schedule;

	private final CalendarWriter calendar;

	private final ReceiptStore receipts;

	private final CalendarSync google;

	private final StyleLearner learner;

	private final GmailService gmail;

	public ApprovalController(ApprovalService service, DocumentService documents, ScheduleStore schedule,
			CalendarWriter calendar, ReceiptStore receipts, CalendarSync google, StyleLearner learner,
			GmailService gmail) {
		this.gmail = gmail;
		this.learner = learner;
		this.google = google;
		this.service = service;
		this.documents = documents;
		this.schedule = schedule;
		this.calendar = calendar;
		this.receipts = receipts;
	}

	@GetMapping("/api/approvals")
	public ApprovalList list(@RequestParam(required = false) String type,
			@RequestParam(required = false) String status) {
		List<ApprovalDto> items = service.list(type, status).stream().map(this::dto).toList();
		return new ApprovalList(items, items.size());
	}

	@PostMapping("/api/approvals/{id}/approve")
	public ApprovalDto approve(@PathVariable long id) {
		return dto(pushIfEvent(service.approve(id)));
	}

	@PostMapping("/api/approvals/{id}/edit")
	public ApprovalDto edit(@PathVariable long id, @RequestBody ApprovalService.Edit body) {
		Item item = pushIfEvent(service.edit(id, body));
		// 사람이 초안을 고쳤으면 어떻게 고쳤는지에서 말투 규칙을 뽑는다.
		if (item.type().equals("draft")) {
			learner.learnLater(item.documentId(), documents.get(item.documentId()).getDraftBody(), item.bodyFinal());
		}
		return dto(item);
	}

	@PostMapping("/api/approvals/{id}/send")
	public ApprovalDto send(@PathVariable long id, @RequestBody SendRequest body) {
		Item pending = service.find(id);
		Document document = pending.type().equals("draft") ? documents.get(pending.documentId()) : null;
		String to = Optional.ofNullable(document)
			.flatMap(gmail::replyAddress)
			.orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NOT_SENDABLE",
					"Gmail에서 가져온 메일의 답장 초안만 보낼 수 있습니다."));
		if (!to.equals(body.to())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID", "받는 사람이 원본 메일의 보낸 사람과 다릅니다.");
		}
		if (body.bodyFinal() == null || body.bodyFinal().isBlank()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID", "bodyFinal 값이 필요합니다.");
		}
		if (!gmail.canSend()) {
			throw new ApiException(HttpStatus.CONFLICT, "GMAIL_SEND_NOT_ALLOWED",
					"메일 보내기 권한이 없습니다. 설정에서 Gmail을 다시 연결해 주세요.");
		}
		String text = body.bodyFinal().strip();
		Item item = service.send(id, text, to, () -> gmail.sendReply(document, text));
		if (item.status().equals("EDITED")) {
			learner.learnLater(item.documentId(), document.getDraftBody(), text);
		}
		return dto(item);
	}

	@PostMapping("/api/approvals/{id}/reject")
	public ApprovalDto reject(@PathVariable long id) {
		return dto(service.reject(id));
	}

	@GetMapping("/api/actions")
	public ActionList actions() {
		List<ActionDto> items = service.actions().stream().map(ApprovalController::dto).toList();
		return new ActionList(items, items.size());
	}

	@PostMapping("/api/actions/{id}/undo")
	public ActionDto undo(@PathVariable long id) {
		return dto(service.undo(id));
	}

	@GetMapping("/api/settings/autonomy")
	public Map<String, String> autonomy() {
		return service.autonomy();
	}

	@PutMapping("/api/settings/autonomy")
	public Map<String, String> updateAutonomy(@RequestBody Map<String, String> body) {
		return service.updateAutonomy(body);
	}

	/** 사람이 승인한 일정은 구글에 다시 승인받지 않고 바로 쓴다. 자율 단계의 자동 승인은 여기를 지나지 않는다. */
	private Item pushIfEvent(Item item) {
		if (item.type().equals("event")) {
			schedule.markDirect(item.refId());
			google.push(item.refId());
		}
		return item;
	}

	private ApprovalDto dto(Item item) {
		// 구글 쓰기 항목은 문서에 속하지 않는다.
		Document document = item.documentId() == null ? null : documents.get(item.documentId());
		String bodyOriginal = null;
		List<StyleStore.Rule> styleRules = null;
		ReceiptController.ReceiptDto receipt = null;
		ScheduleDtos.TaskDto task = null;
		ScheduleDtos.EventDto event = null;
		String calendarOp = null;
		String category = null;
		Float confidence = null;
		String evidence = null;
		String sendTo = item.sentTo();
		Boolean sendReady = null;
		switch (item.type()) {
			case "draft" -> {
				bodyOriginal = document.getDraftBody();
				styleRules = documents.styleRulesOf(document);
				if (item.status().equals("PENDING")) {
					sendTo = gmail.replyAddress(document).orElse(null);
					sendReady = sendTo == null ? null : gmail.canSend();
				}
			}
			case "receipt" -> receipt = receipts.find(item.refId()).map(ReceiptController::dto).orElse(null);
			case "task" -> {
				task = schedule.task(item.refId()).map(ScheduleDtos::task).orElse(null);
				evidence = task == null ? null : task.evidence();
			}
			case "event" -> {
				event = schedule.event(item.refId())
					.map(e -> ScheduleDtos.event(e, schedule.registeredEvents()))
					.orElse(null);
				evidence = event == null ? null : event.evidence();
			}
			case "calendar" -> {
				calendarOp = calendar.write(item.refId()).op();
				event = ScheduleDtos.event(calendar.event(item.refId()), schedule.registeredEvents());
			}
			default -> {
				category = document.getCategory();
				confidence = document.getConfidence();
			}
		}
		return new ApprovalDto(item.id(), item.type(), item.status(), item.autonomy(), item.documentId(),
				service.title(item), kst(item.createdAt()), bodyOriginal, item.bodyFinal(), receipt, task, event,
				calendarOp, item.suggestedCategory(), category, confidence, evidence,
				styleRules, sendTo, sendReady, kst(item.sentAt()));
	}

	private static ActionDto dto(Action a) {
		boolean undoable = a.undoneAt() == null && !a.kind().equals(ApprovalService.SENT);
		return new ActionDto(a.id(), a.kind(), a.summary(), kst(a.at()), undoable, kst(a.undoneAt()), a.approvalId(),
				a.documentId(), a.autonomy());
	}

	private static OffsetDateTime kst(OffsetDateTime time) {
		return time == null ? null : time.atZoneSameInstant(Zones.KST).toOffsetDateTime();
	}

}
