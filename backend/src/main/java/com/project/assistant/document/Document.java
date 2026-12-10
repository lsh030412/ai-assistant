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

	/** 계약의 Category */
	public static final java.util.Set<String> CATEGORIES = java.util.Set.of("견적/주문", "결제/정산", "일정/약속", "문의/요청",
			"서류/증빙", "공지/광고", "기타");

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

	/** 걸러낸 항목과 사유(JSON 배열) */
	private String warnings;

	private Boolean needsReply;

	private String draftBody;

	private OffsetDateTime draftCreatedAt;

	/** 초안에 적용한 말투 규칙(JSON 배열) */
	private String draftRules;

	/** 처리한 모델의 위치(cloud, local) */
	private String processedBy;

	@Column(nullable = false)
	private OffsetDateTime createdAt;

	@Column(nullable = false)
	private OffsetDateTime updatedAt;

	/** 가져온 곳의 식별자(Gmail 메시지 id). 올린 파일은 null */
	private String externalId;

	protected Document() {
	}

	/** Gmail에서 가져온 메일. 파일 이름은 없다. */
	public static Document gmail(String messageId, String storedPath, OffsetDateTime now) {
		Document document = new Document("gmail", FileType.EML, null, storedPath, "(제목 없음)", now);
		document.externalId = messageId;
		return document;
	}

	/** Slack 메시지. 같은 채널·같은 ts는 한 번만 저장된다(externalId). */
	public static Document slack(String externalId, String storedPath, OffsetDateTime now) {
		Document document = new Document("slack", FileType.SLACK_MSG, null, storedPath, "(Slack 메시지)", now);
		document.externalId = externalId;
		return document;
	}

	/** 사내 메신저 대화 한 묶음. */
	public static Document chat(String externalId, String storedPath, OffsetDateTime now) {
		Document document = new Document("messenger", FileType.CHAT_MSG, null, storedPath, "(메신저 대화)", now);
		document.externalId = externalId;
		return document;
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

	/** 읽기 결과를 담는다. 상태는 바꾸지 않는다(분석이 끝나야 READY). */
	public void storeRead(String title, String sender, OffsetDateTime receivedAt, String rawText, OffsetDateTime now) {
		if (title != null && !title.isBlank()) {
			this.title = title;
		}
		this.sender = sender;
		this.receivedAt = receivedAt;
		this.rawText = rawText;
		this.updatedAt = now;
	}

	/** 분류·요약 결과를 담는다. */
	public void storeUnderstanding(String category, Float confidence, String summary, String warnings,
			String processedBy, OffsetDateTime now) {
		this.category = category;
		this.confidence = confidence;
		this.summary = summary;
		this.warnings = warnings;
		this.processedBy = processedBy;
		this.updatedAt = now;
	}

	/** 답장 필요 여부와 초안. 초안은 어디로도 발송되지 않는다. */
	public void storeReply(boolean needsReply, String draftBody, String draftRules, OffsetDateTime now) {
		this.needsReply = needsReply;
		this.draftBody = draftBody;
		this.draftCreatedAt = draftBody == null ? null : now;
		this.draftRules = draftBody == null ? null : draftRules;
	}

	public Boolean getNeedsReply() {
		return needsReply;
	}

	public String getDraftBody() {
		return draftBody;
	}

	public String getDraftRules() {
		return draftRules;
	}

	public OffsetDateTime getDraftCreatedAt() {
		return draftCreatedAt;
	}

	public void markReady(OffsetDateTime now) {
		this.failureReason = null;
		this.status = DocumentStatus.READY;
		this.updatedAt = now;
	}

	/** 다시 처리하려고 처리 결과를 지우고 접수 상태로 되돌린다. 원본과 사용자가 만든 항목은 그대로다. */
	public void resetForReprocess(OffsetDateTime now) {
		this.category = null;
		this.confidence = null;
		this.summary = null;
		this.warnings = null;
		this.processedBy = null;
		this.failureReason = null;
		this.needsReply = null;
		this.draftBody = null;
		this.draftCreatedAt = null;
		this.draftRules = null;
		this.status = DocumentStatus.UPLOADED;
		this.updatedAt = now;
	}

	public void markFailed(String reason, OffsetDateTime now) {
		this.needsReply = null;
		this.draftBody = null;
		this.draftCreatedAt = null;
		this.draftRules = null;
		this.category = null;
		this.confidence = null;
		this.summary = null;
		this.warnings = null;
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

	public String getWarnings() {
		return warnings;
	}

	public String getProcessedBy() {
		return processedBy;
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
