package com.project.assistant.api;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.project.assistant.approval.ApprovalService;
import com.project.assistant.common.Zones;
import com.project.assistant.document.Document;
import com.project.assistant.document.DocumentService;
import com.project.assistant.document.DocumentStatus;
import com.project.assistant.document.Warning;
import com.project.assistant.receipt.ReceiptStore;
import com.project.assistant.understanding.ExtractionStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 계약의 input 태그 중 단계 1 범위: 업로드, 문서 목록·상세, 원본. */
@RestController
public class DocumentController {

	private final DocumentService service;

	private final ExtractionStore extractions;

	private final ReceiptStore receipts;

	private final ApprovalService approvals;

	public DocumentController(DocumentService service, ExtractionStore extractions, ReceiptStore receipts,
			ApprovalService approvals) {
		this.approvals = approvals;
		this.receipts = receipts;
		this.service = service;
		this.extractions = extractions;
	}

	public record UploadResult(long documentId, DocumentStatus status) {
	}

	/** 계약의 DocumentSummary */
	public record DocumentSummary(long id, String source, String fileType, String originalFilename, String title,
			OffsetDateTime receivedAt, DocumentStatus status, String category, Float confidence,
			OffsetDateTime createdAt) {
	}

	public record DocumentPage(List<DocumentSummary> items, long total) {
	}

	/** 계약의 Task */
	public record TaskDto(long id, String title, LocalDate due, boolean done, String note, String origin,
			String evidence, Long sourceDocumentId, String approvalStatus, Long approvalId) {
	}

	/** 계약의 Event. 시각은 한국 시간(+09:00)으로 돌려준다. */
	public record EventDto(long id, String title, OffsetDateTime start, OffsetDateTime end, boolean allDay,
			String location, String note, String origin, String evidence, Long sourceDocumentId, String syncState, String approvalStatus,
			Long approvalId) {
	}

	/** 계약의 Entity */
	public record EntityDto(long id, String name, String type, Long value, List<String> aliases, String evidence,
			long sourceDocumentId) {
	}

	/** 계약의 DocumentDetail */
	public record DocumentDetail(long id, String source, String fileType, String originalFilename, String title,
			OffsetDateTime receivedAt, DocumentStatus status, String category, Float confidence,
			OffsetDateTime createdAt, String sender, String summary, String rawText, boolean hasOriginal,
			String processedBy, String failureReason, List<TaskDto> tasks, List<EventDto> events,
			List<EntityDto> entities, List<Warning> warnings, Boolean needsReply, DraftDto draft, Long receiptId) {
	}

	/** 계약의 ReplyDraft */
	public record DraftDto(String body, OffsetDateTime createdAt) {
	}

	@PostMapping(path = "/api/uploads", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ResponseEntity<UploadResult> upload(@RequestParam("file") MultipartFile file) throws IOException {
		Document document = service.accept(file.getOriginalFilename(), file.getBytes());
		return ResponseEntity.status(HttpStatus.ACCEPTED)
			.body(new UploadResult(document.getId(), DocumentStatus.UPLOADED));
	}

	@GetMapping("/api/documents")
	public DocumentPage list(@RequestParam(required = false) String status,
			@RequestParam(required = false) String category, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		Page<Document> result = service.list(status, category, page, size);
		return new DocumentPage(result.getContent().stream().map(DocumentController::summary).toList(),
				result.getTotalElements());
	}

	@GetMapping("/api/documents/{id}")
	public DocumentDetail get(@PathVariable long id) {
		Document d = service.get(id);
		Map<String, ApprovalService.Item> items = approvals.byDocument(id);
		List<TaskDto> tasks = extractions.tasks(id).stream().map(t -> dto(t, items.get("task:" + t.id()))).toList();
		List<EventDto> events = extractions.events(id)
			.stream()
			.map(e -> dto(e, items.get("event:" + e.id())))
			.toList();
		List<EntityDto> entities = extractions.entities(id)
			.stream()
			.map(e -> new EntityDto(e.id(), e.name(), e.type(), e.value(), e.aliases(), e.evidence(),
					e.sourceDocumentId()))
			.toList();
		return new DocumentDetail(d.getId(), d.getSource(), d.getFileType().value(), d.getOriginalFilename(),
				d.getTitle(), kst(d.getReceivedAt()), d.getStatus(), d.getCategory(), d.getConfidence(),
				kst(d.getCreatedAt()), d.getSender(), d.getSummary(), d.getRawText(), d.getStoredPath() != null,
				d.getProcessedBy(), d.getFailureReason(), tasks, events, entities, service.warningsOf(d), d.getNeedsReply(),
				d.getDraftBody() == null ? null : new DraftDto(d.getDraftBody(), kst(d.getDraftCreatedAt())),
				receipts.idByDocument(id).orElse(null));
	}

	@PostMapping("/api/documents/{id}/reprocess")
	public ResponseEntity<UploadResult> reprocess(@PathVariable long id) {
		Document document = service.reprocess(id);
		return ResponseEntity.status(HttpStatus.ACCEPTED)
			.body(new UploadResult(document.getId(), document.getStatus()));
	}

	@GetMapping("/api/documents/{id}/original")
	public ResponseEntity<byte[]> original(@PathVariable long id) {
		Document d = service.get(id);
		byte[] content = service.original(d);
		ContentDisposition disposition = ContentDisposition.inline()
			.filename(d.getOriginalFilename() == null ? "mail.eml" : d.getOriginalFilename(),
					StandardCharsets.UTF_8)
			.build();
		return ResponseEntity.ok()
			.contentType(MediaType.APPLICATION_OCTET_STREAM)
			.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
			.body(content);
	}

	static TaskDto dto(ExtractionStore.TaskRow t, ApprovalService.Item approval) {
		return new TaskDto(t.id(), t.title(), t.due(), t.done(), t.note(), t.origin(), t.evidence(),
				t.sourceDocumentId(), approval == null ? null : approval.status(),
				approval == null ? null : approval.id());
	}

	static EventDto dto(ExtractionStore.EventRow e, ApprovalService.Item approval) {
		return new EventDto(e.id(), e.title(), kst(e.start()), kst(e.end()), e.allDay(), e.location(), e.note(),
				e.origin(), e.evidence(), e.sourceDocumentId(), "LOCAL_ONLY",
				approval == null ? null : approval.status(), approval == null ? null : approval.id());
	}

	/** 시각은 한국 시간(+09:00)으로 돌려준다. */
	private static OffsetDateTime kst(OffsetDateTime time) {
		return time == null ? null : time.atZoneSameInstant(Zones.KST).toOffsetDateTime();
	}

	private static DocumentSummary summary(Document d) {
		return new DocumentSummary(d.getId(), d.getSource(), d.getFileType().value(), d.getOriginalFilename(),
				d.getTitle(), kst(d.getReceivedAt()), d.getStatus(), d.getCategory(), d.getConfidence(),
				kst(d.getCreatedAt()));
	}

}
