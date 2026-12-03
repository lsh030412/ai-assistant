package com.project.assistant.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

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
import com.project.assistant.common.Zones;
import com.project.assistant.document.Document;
import com.project.assistant.document.DocumentService;
import com.project.assistant.receipt.ReceiptStore;
import com.project.assistant.understanding.ExtractionStore;

/** 계약의 approvals 태그와 자율 단계 설정. 발송 경로는 없다. */
@RestController
public class ApprovalController {

	/** 계약의 ApprovalItem. type에 맞는 칸만 채운다. */
	public record ApprovalDto(long id, String type, String status, String autonomy, long documentId, String title,
			OffsetDateTime createdAt, String bodyOriginal, String bodyFinal, ReceiptController.ReceiptDto receipt,
			DocumentController.TaskDto task, DocumentController.EventDto event, String suggestedCategory,
			String category, Float confidence, String evidence) {
	}

	public record ApprovalList(List<ApprovalDto> items, long total) {
	}

	/** 계약의 ActionLog */
	public record ActionDto(long id, String kind, String summary, OffsetDateTime at, boolean undoable,
			OffsetDateTime undoneAt, long approvalId, long documentId, String autonomy) {
	}

	public record ActionList(List<ActionDto> items, long total) {
	}

	private final ApprovalService service;

	private final DocumentService documents;

	private final ExtractionStore extractions;

	private final ReceiptStore receipts;

	public ApprovalController(ApprovalService service, DocumentService documents, ExtractionStore extractions,
			ReceiptStore receipts) {
		this.service = service;
		this.documents = documents;
		this.extractions = extractions;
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
		return dto(service.approve(id));
	}

	@PostMapping("/api/approvals/{id}/edit")
	public ApprovalDto edit(@PathVariable long id, @RequestBody ApprovalService.Edit body) {
		return dto(service.edit(id, body));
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

	private ApprovalDto dto(Item item) {
		Document document = documents.get(item.documentId());
		String bodyOriginal = null;
		ReceiptController.ReceiptDto receipt = null;
		DocumentController.TaskDto task = null;
		DocumentController.EventDto event = null;
		String category = null;
		Float confidence = null;
		String evidence = null;
		switch (item.type()) {
			case "draft" -> bodyOriginal = document.getDraftBody();
			case "receipt" -> receipt = receipts.find(item.refId()).map(ReceiptController::dto).orElse(null);
			case "task" -> {
				task = extractions.tasks(item.documentId())
					.stream()
					.filter(t -> t.id() == item.refId())
					.map(t -> DocumentController.dto(t, item))
					.findFirst()
					.orElse(null);
				evidence = task == null ? null : task.evidence();
			}
			case "event" -> {
				event = extractions.events(item.documentId())
					.stream()
					.filter(e -> e.id() == item.refId())
					.map(e -> DocumentController.dto(e, item))
					.findFirst()
					.orElse(null);
				evidence = event == null ? null : event.evidence();
			}
			default -> {
				category = document.getCategory();
				confidence = document.getConfidence();
			}
		}
		return new ApprovalDto(item.id(), item.type(), item.status(), item.autonomy(), item.documentId(),
				service.title(item), kst(item.createdAt()), bodyOriginal, item.bodyFinal(), receipt, task, event,
				item.suggestedCategory(), category, confidence, evidence);
	}

	private static ActionDto dto(Action a) {
		return new ActionDto(a.id(), a.kind(), a.summary(), kst(a.at()), a.undoneAt() == null, kst(a.undoneAt()),
				a.approvalId(), a.documentId(), a.autonomy());
	}

	private static OffsetDateTime kst(OffsetDateTime time) {
		return time == null ? null : time.atZoneSameInstant(Zones.KST).toOffsetDateTime();
	}

}
