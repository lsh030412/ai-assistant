package com.project.assistant.api;

import java.time.OffsetDateTime;
import java.util.List;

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

import com.project.assistant.document.Document;
import com.project.assistant.document.DocumentService;
import com.project.assistant.document.DocumentStatus;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 계약의 input 태그 중 단계 1 범위: 업로드, 문서 목록·상세, 원본. */
@RestController
public class DocumentController {

	private final DocumentService service;

	public DocumentController(DocumentService service) {
		this.service = service;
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

	/** 계약의 DocumentDetail. 분류·요약·추출 결과는 단계 2부터 채워지고, 지금은 비어 있다. */
	public record DocumentDetail(long id, String source, String fileType, String originalFilename, String title,
			OffsetDateTime receivedAt, DocumentStatus status, String category, Float confidence,
			OffsetDateTime createdAt, String sender, String summary, String rawText, boolean hasOriginal,
			String failureReason, List<Object> tasks, List<Object> events, List<Object> entities) {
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
		return new DocumentDetail(d.getId(), d.getSource(), d.getFileType().value(), d.getOriginalFilename(),
				d.getTitle(), d.getReceivedAt(), d.getStatus(), d.getCategory(), d.getConfidence(), d.getCreatedAt(),
				d.getSender(), d.getSummary(), d.getRawText(), d.getStoredPath() != null, d.getFailureReason(),
				List.of(), List.of(), List.of());
	}

	@GetMapping("/api/documents/{id}/original")
	public ResponseEntity<byte[]> original(@PathVariable long id) {
		Document d = service.get(id);
		byte[] content = service.original(d);
		ContentDisposition disposition = ContentDisposition.inline()
			.filename(d.getOriginalFilename(), StandardCharsets.UTF_8)
			.build();
		return ResponseEntity.ok()
			.contentType(MediaType.APPLICATION_OCTET_STREAM)
			.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
			.body(content);
	}

	private static DocumentSummary summary(Document d) {
		return new DocumentSummary(d.getId(), d.getSource(), d.getFileType().value(), d.getOriginalFilename(),
				d.getTitle(), d.getReceivedAt(), d.getStatus(), d.getCategory(), d.getConfidence(), d.getCreatedAt());
	}

}
