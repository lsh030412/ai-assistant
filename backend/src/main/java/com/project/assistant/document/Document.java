package com.project.assistant.document;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 올리거나 가져온 문서 한 건. */
@Entity
@Table(name = "documents")
public class Document {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false)
	private String source;

	@Column(name = "file_type", nullable = false)
	private String fileType;

	private String originalFilename;

	private String storedPath;

	@Column(nullable = false)
	private String title;

	private String sender;

	private OffsetDateTime receivedAt;

	private String rawText;

	private String summary;

	private String category;

	private Float confidence;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private DocumentStatus status;

	private String failureReason;

	@Column(nullable = false)
	private OffsetDateTime createdAt;

	@Column(nullable = false)
	private OffsetDateTime updatedAt;

	protected Document() {
	}

	public Document(String source, FileType fileType, String originalFilename, String storedPath, String title,
			OffsetDateTime now) {
		this.source = source;
		this.fileType = fileType.value();
		this.originalFilename = originalFilename;
		this.storedPath = storedPath;
		this.title = title;
		this.status = DocumentStatus.UPLOADED;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public void markProcessing(OffsetDateTime now) {
		this.status = DocumentStatus.PROCESSING;
		this.updatedAt = now;
	}

	public void markReady(String title, String sender, OffsetDateTime receivedAt, String rawText, OffsetDateTime now) {
		if (title != null && !title.isBlank()) {
			this.title = title;
		}
		this.sender = sender;
		this.receivedAt = receivedAt;
		this.rawText = rawText;
		this.failureReason = null;
		this.status = DocumentStatus.READY;
		this.updatedAt = now;
	}

	public void markFailed(String reason, OffsetDateTime now) {
		this.failureReason = reason;
		this.status = DocumentStatus.FAILED;
		this.updatedAt = now;
	}

	public Long getId() {
		return id;
	}

	public String getSource() {
		return source;
	}

	public FileType getFileType() {
		return FileType.fromValue(fileType);
	}

	public String getOriginalFilename() {
		return originalFilename;
	}

	public String getStoredPath() {
		return storedPath;
	}

	public String getTitle() {
		return title;
	}

	public String getSender() {
		return sender;
	}

	public OffsetDateTime getReceivedAt() {
		return receivedAt;
	}

	public String getRawText() {
		return rawText;
	}

	public String getSummary() {
		return summary;
	}

	public String getCategory() {
		return category;
	}

	public Float getConfidence() {
		return confidence;
	}

	public DocumentStatus getStatus() {
		return status;
	}

	public String getFailureReason() {
		return failureReason;
	}

	public OffsetDateTime getCreatedAt() {
		return createdAt;
	}

	public OffsetDateTime getUpdatedAt() {
		return updatedAt;
	}

}
