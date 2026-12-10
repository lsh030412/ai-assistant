package com.project.assistant.document;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.project.assistant.schedule.TaskOwners;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.project.assistant.llm.LlmClient;
import com.project.assistant.approval.ApprovalService;

import com.project.assistant.common.ApiException;
import com.project.assistant.input.InputAdapter;
import com.project.assistant.input.InputAdapter.InputFile;
import com.project.assistant.input.InputAdapter.ParsedInput;
import com.project.assistant.input.InputReadException;
import com.project.assistant.input.UploadAdapter;
import com.project.assistant.memory.MemoryIndexer;
import com.project.assistant.ocr.OcrException;
import com.project.assistant.ocr.OcrService;
import com.project.assistant.receipt.ReceiptStore;
import com.project.assistant.style.StyleStore;
import com.project.assistant.understanding.ExtractionStore;
import com.project.assistant.understanding.Understanding;
import com.project.assistant.understanding.UnderstandingService;
import com.project.assistant.understanding.UnderstandingService.UnderstandingException;

import jakarta.annotation.PreDestroy;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
public class DocumentService implements SmartInitializingSingleton {

	/** 계약: 파일 최대 10MB */
	public static final int MAX_UPLOAD_BYTES = 10 * 1024 * 1024;

	private static final Logger log = LoggerFactory.getLogger(DocumentService.class);

	private final DocumentRepository repository;

	private final OriginalFileStore store;

	private final InputAdapter uploadAdapter;

	private final UnderstandingService understanding;

	private final ExtractionStore extractions;

	private final JsonMapper json;

	private final OcrService ocr;

	private final ReceiptStore receipts;

	private final ApprovalService approvals;

	private final TransactionTemplate transaction;

	private final MemoryIndexer memory;

	/** 읽기는 한 줄로 차례대로 처리한다. 단계 2부터 이 자리에 이해 파이프라인이 들어온다. */
	private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "document-processor");
		thread.setDaemon(true);
		return thread;
	});

	private final StyleStore styles;

	private final TaskOwners owners;

	public DocumentService(DocumentRepository repository, OriginalFileStore store, UploadAdapter uploadAdapter,
			UnderstandingService understanding, ExtractionStore extractions, JsonMapper json,
			OcrService ocr, ReceiptStore receipts, ApprovalService approvals, TransactionTemplate transaction,
			MemoryIndexer memory, StyleStore styles, TaskOwners owners) {
		this.owners = owners;
		this.styles = styles;
		this.memory = memory;
		this.approvals = approvals;
		this.transaction = transaction;
		this.ocr = ocr;
		this.receipts = receipts;
		this.repository = repository;
		this.store = store;
		this.uploadAdapter = uploadAdapter;
		this.understanding = understanding;
		this.extractions = extractions;
		this.json = json;
	}

	@PreDestroy
	void shutdown() {
		worker.shutdown();
	}

	/** 웹 서버가 요청을 받기 전에 복구한다. 뒤에 하면 방금 올린 문서까지 한 번 더 처리한다. */
	@Override
	public void afterSingletonsInstantiated() {
		recoverPending();
	}

	/** 서버가 꺼지는 바람에 읽기가 끝나지 않은 문서(UPLOADED, PROCESSING)를 다시 처리한다. */
	void recoverPending() {
		for (Document document : repository.findByStatusIn(List.of(DocumentStatus.UPLOADED, DocumentStatus.PROCESSING))) {
			long id = document.getId();
			worker.execute(() -> process(id));
		}
	}

	/** 접수: 원본을 저장하고 UPLOADED 문서를 만든 뒤, 읽기는 뒤에서 진행한다. */
	public Document accept(String rawFilename, byte[] content) {
		String filename = baseName(rawFilename);
		FileType type = FileType.fromFilename(filename)
			.orElseThrow(() -> new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_TYPE",
					"지원하지 않는 파일 형식입니다. .eml, .txt, .png, .jpg, .pdf, .csv만 올릴 수 있습니다."));
		if (content.length == 0) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "빈 파일입니다.");
		}
		if (content.length > MAX_UPLOAD_BYTES) {
			throw fileTooLarge();
		}
		String storedPath = store.save(content, type);
		Document document = repository
			.save(new Document(uploadAdapter.source(type), type, filename, storedPath, filename, OffsetDateTime.now()));
		long id = document.getId();
		owners.uploaded(id);
		worker.execute(() -> process(id));
		return document;
	}

	public boolean hasExternalId(String externalId) {
		return repository.existsByExternalId(externalId);
	}

	/** Gmail에서 가져온 메일 원본(.eml)을 접수한다. 이후 처리는 업로드와 같다. */
	public Document acceptMail(String messageId, byte[] raw) {
		String storedPath = store.save(raw, FileType.EML);
		Document document = repository.save(Document.gmail(messageId, storedPath, OffsetDateTime.now()));
		long id = document.getId();
		worker.execute(() -> process(id));
		return document;
	}

	/** Slack에서 가져온 메시지(머리글+본문 텍스트)를 접수한다. 이후 처리는 업로드와 같다. */
	public Document acceptSlack(String externalId, byte[] text) {
		String storedPath = store.save(text, FileType.SLACK_MSG);
		Document document = repository.save(Document.slack(externalId, storedPath, OffsetDateTime.now()));
		long id = document.getId();
		worker.execute(() -> process(id));
		return document;
	}

	/** 사내 메신저의 대화 묶음을 접수한다. 이후 처리는 업로드와 같다. */
	public Document acceptChat(String externalId, byte[] text) {
		String storedPath = store.save(text, FileType.CHAT_MSG);
		Document document = repository.save(Document.chat(externalId, storedPath, OffsetDateTime.now()));
		long id = document.getId();
		worker.execute(() -> process(id));
		return document;
	}

	public static ApiException fileTooLarge() {
		return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "파일이 너무 큽니다. 최대 10MB까지 올릴 수 있습니다.");
	}

	/** PROCESSING → READY 또는 FAILED. 읽기 다음에 분류·요약·추출을 하고, 어떤 실패도 문서 상태로 남기고 밖으로 던지지 않는다. */
	void process(long id) {
		try {
			Document document = repository.findById(id).orElse(null);
			if (document == null) {
				return;
			}
			document.markProcessing(OffsetDateTime.now());
			document = repository.save(document);
			try {
				byte[] content = store.read(document.getStoredPath());
				ParsedInput parsed = uploadAdapter
					.read(new InputFile(
						document.getOriginalFilename() == null ? document.getTitle() : document.getOriginalFilename(),
						document.getFileType(), content));
				String rawText = parsed.rawText();
				if (document.getFileType() == FileType.IMAGE) {
					String text = ocr.read(content, (content[0] & 0xFF) == 0x89 ? "png" : "jpg");
					rawText = text.isBlank() ? null : text;
				}
				document.storeRead(parsed.title(), parsed.sender(), parsed.receivedAt(), rawText, OffsetDateTime.now());
				document = repository.save(document);
				understand(document);
				memory.indexQuietly(id);
				return;
			}
			catch (InputReadException ex) {
				log.info("문서 {} 읽기 실패: {}", id, ex.getMessage());
				document.markFailed(ex.getMessage(), OffsetDateTime.now());
			}
			catch (IOException ex) {
				log.warn("문서 {} 원본 파일을 읽지 못함", id, ex);
				document.markFailed("저장된 원본 파일을 읽지 못했습니다.", OffsetDateTime.now());
			}
			catch (OcrException ex) {
				log.info("문서 {} 글자 읽기 실패: {}", id, ex.getMessage());
				document.markFailed(ex.getMessage(), OffsetDateTime.now());
			}
			catch (UnderstandingException ex) {
				log.info("문서 {} 분석 실패: {}", id, ex.getMessage());
				approvals.clear(id);
				extractions.clear(id);
				receipts.clear(id);
				memory.remove(id);
				document.markFailed(ex.getMessage(), OffsetDateTime.now());
			}
			repository.save(document);
		}
		catch (RuntimeException ex) {
			log.error("문서 {} 처리 중 예상하지 못한 오류", id, ex);
			markFailedQuietly(id);
		}
	}

	/** 분류·요약·추출. 글자를 읽지 못한 문서(OCR 전의 이미지, 텍스트 층 없는 PDF)는 모델을 부르지 않고 읽기만 끝낸다. */
	private void understand(Document document) throws UnderstandingException {
		if (document.getRawText() == null || document.getRawText().isBlank()) {
			approvals.clear(document.getId());
			extractions.clear(document.getId());
			receipts.clear(document.getId());
			document.markReady(OffsetDateTime.now());
			repository.save(document);
			return;
		}
		boolean replyable = replyable(document);
		StyleStore.Applied style = styles.applicable(replyable
				? document.getTitle() + "\n" + document.getSender() + "\n" + document.getRawText() : "");
		if (!replyable) {
			style = new StyleStore.Applied(List.of(), "");
		}
		LlmClient.Route route = understanding.route(document, document.getRawText(), style.section());
		Understanding result = understanding.understand(document, document.getRawText(), style.section(), route);
		String appliedRules = style.rules().isEmpty() ? null : json.writeValueAsString(style.rules());
		OffsetDateTime now = OffsetDateTime.now();
		// 추출 결과, 문서 상태, 승인 항목은 함께 저장되거나 함께 취소된다.
		transaction.executeWithoutResult(status -> store(document, result, appliedRules, route.location(), now));
	}

	private static boolean replyable(Document document) {
		return document.getFileType() == FileType.EML || document.getFileType() == FileType.KAKAO_TXT;
	}

	private void store(Document document, Understanding result, String appliedRules, String location,
			OffsetDateTime now) {
		extractions.replace(document.getId(), result, now);
		owners.assign(document.getId(), document.getFileType() == FileType.CHAT_MSG, document.getRawText());
		document.storeUnderstanding(result.category(), result.confidence(), result.summary(),
				warningsJson(result.warnings()), location, now);
		boolean replyable = replyable(document);
		document.storeReply(replyable && result.needsReply(), replyable ? result.replyDraft() : null, appliedRules, now);
		receipts.save(document.getId(), document.getFileType() == FileType.IMAGE ? result.receipt() : null);
		document.markReady(now);
		approvals.createFor(repository.saveAndFlush(document));
	}

	private String warningsJson(List<Warning> warnings) {
		if (warnings.isEmpty()) {
			return null;
		}
		return json.writeValueAsString(warnings);
	}

	/** 초안을 만들 때 적용한 말투 규칙 */
	public List<StyleStore.Rule> styleRulesOf(Document document) {
		if (document.getDraftRules() == null) {
			return List.of();
		}
		return json.readValue(document.getDraftRules(), new TypeReference<List<StyleStore.Rule>>() {
		});
	}

	/** 저장된 warnings(JSON)를 목록으로 돌려준다. */
	public List<Warning> warningsOf(Document document) {
		if (document.getWarnings() == null) {
			return List.of();
		}
		try {
			return json.readValue(document.getWarnings(), new TypeReference<List<Warning>>() {
			});
		}
		catch (JacksonException ex) {
			return List.of();
		}
	}

	/** FAILED 문서를 다시 처리한다. 접수 상태로 되돌리고 뒤에서 처리한다. */
	public Document reprocess(long id) {
		Document document = get(id);
		if (document.getStatus() != DocumentStatus.FAILED) {
			throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "실패한 문서만 다시 처리할 수 있습니다.");
		}
		approvals.clear(id);
		extractions.clear(id);
		receipts.clear(id);
		memory.remove(id);
		document.resetForReprocess(OffsetDateTime.now());
		document = repository.save(document);
		worker.execute(() -> process(id));
		return document;
	}

	private void markFailedQuietly(long id) {
		try {
			repository.findById(id).ifPresent(document -> {
				document.markFailed("처리 중 오류가 발생했습니다.", OffsetDateTime.now());
				repository.save(document);
			});
		}
		catch (RuntimeException ex) {
			log.error("문서 {} 실패 상태를 기록하지 못함", id, ex);
		}
	}

	public Page<Document> list(String status, String category, int page, int size) {
		if (page < 0 || size < 1 || size > 100) {
			throw badRequest("page는 0 이상, size는 1~100이어야 합니다.");
		}
		List<Specification<Document>> filters = new ArrayList<>();
		if (status != null) {
			DocumentStatus parsed;
			try {
				parsed = DocumentStatus.valueOf(status);
			}
			catch (IllegalArgumentException ex) {
				throw badRequest("status는 UPLOADED, PROCESSING, READY, FAILED 중 하나여야 합니다.");
			}
			filters.add((root, query, cb) -> cb.equal(root.get("status"), parsed));
		}
		if (category != null) {
			if (!Document.CATEGORIES.contains(category)) {
				throw badRequest("category가 올바르지 않습니다.");
			}
			filters.add((root, query, cb) -> cb.equal(root.get("category"), category));
		}
		var hidden = owners.hiddenDocuments();
		if (!hidden.isEmpty()) {
			filters.add((root, query, cb) -> cb.not(root.get("id").in(hidden)));
		}
		Specification<Document> spec = Specification.allOf(filters);
		Sort sort = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"));
		return repository.findAll(spec, PageRequest.of(page, size, sort));
	}

	public Document get(long id) {
		if (owners.hiddenDocuments().contains(id)) {
			throw notFound();
		}
		return repository.findById(id).orElseThrow(DocumentService::notFound);
	}

	/** 원본이 있는 문서의 원본 바이트 */
	public byte[] original(Document document) {
		if (document.getStoredPath() == null) {
			throw notFound();
		}
		try {
			return store.read(document.getStoredPath());
		}
		catch (IOException ex) {
			log.warn("문서 {} 원본 파일이 없음", document.getId(), ex);
			throw notFound();
		}
	}

	private static ApiException badRequest(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST", message);
	}

	private static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "요청한 항목을 찾을 수 없습니다.");
	}

	/** 브라우저가 경로까지 보내는 경우를 대비해 파일 이름만 남긴다. */
	private static String baseName(String name) {
		if (name == null) {
			return "";
		}
		int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
		return name.substring(slash + 1).strip();
	}

}
