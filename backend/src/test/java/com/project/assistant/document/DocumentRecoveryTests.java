package com.project.assistant.document;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.project.assistant.FakeLlmConfig;

/** 서버가 꺼져 읽기가 끝나지 않은 채 남은 문서는 다음 시작 때 다시 처리된다. */
@SpringBootTest(properties = { "app.upload-dir=build/tmp/recovery-uploads", "app.llm.min-interval-ms=0",
		"app.llm.cloud-enabled=true" })
@Import(FakeLlmConfig.class)
class DocumentRecoveryTests {

	@Autowired
	private DocumentRepository repository;

	@Autowired
	private OriginalFileStore store;

	@Autowired
	private DocumentService service;

	@Test
	void documentsLeftUnfinishedAreProcessedAgain() throws Exception {
		byte[] csv = "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8);
		Document uploaded = repository.save(new Document("upload", FileType.CSV, "left-uploaded.csv",
				store.save(csv, FileType.CSV), "left-uploaded.csv", OffsetDateTime.now()));
		Document processing = new Document("upload", FileType.CSV, "left-processing.csv", store.save(csv, FileType.CSV),
				"left-processing.csv", OffsetDateTime.now());
		processing.markProcessing(OffsetDateTime.now());
		processing = repository.save(processing);

		service.recoverPending();

		for (Document left : new Document[] { uploaded, processing }) {
			assertThat(awaitFinished(left.getId()).getStatus()).as(left.getTitle()).isEqualTo(DocumentStatus.READY);
		}
	}

	@Test
	void unfinishedDocumentWhoseOriginalIsGoneBecomesFailed() throws Exception {
		Document lost = repository.save(new Document("upload", FileType.CSV, "lost.csv", "no-such-file.csv", "lost.csv",
				OffsetDateTime.now()));

		service.recoverPending();

		Document result = awaitFinished(lost.getId());
		assertThat(result.getStatus()).isEqualTo(DocumentStatus.FAILED);
		assertThat(result.getFailureReason()).isNotBlank();
	}

	private Document awaitFinished(long id) throws InterruptedException {
		long deadline = System.currentTimeMillis() + 15_000;
		while (System.currentTimeMillis() < deadline) {
			Document document = repository.findById(id).orElseThrow();
			if (document.getStatus() == DocumentStatus.READY || document.getStatus() == DocumentStatus.FAILED) {
				return document;
			}
			Thread.sleep(50);
		}
		throw new AssertionError("15초 안에 끝나지 않았습니다: " + id);
	}

}
