package com.project.assistant.memory;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.project.assistant.understanding.InstructionDetector;

/** 문서 원문을 조각내 임베딩해 저장한다. 처리 직후와 질문 직전에 부른다. */
@Service
public class MemoryIndexer {

	private static final int BATCH = 8;

	private static final Logger log = LoggerFactory.getLogger(MemoryIndexer.class);

	private final ChunkStore store;

	private final EmbeddingGateway embeddings;

	private final TransactionTemplate transaction;

	public MemoryIndexer(ChunkStore store, EmbeddingGateway embeddings, TransactionTemplate transaction) {
		this.store = store;
		this.embeddings = embeddings;
		this.transaction = transaction;
	}

	public synchronized void index(long documentId) throws EmbeddingException {
		String text = store.readyText(documentId);
		// AI에게 내리는 지시처럼 보이는 줄부터는 검색에 넣지 않는다. 답이 그 지시를 "할 일"처럼 전할 수 있다.
		List<String> chunks = Chunker.split(InstructionDetector.trustedPart(text));
		if (chunks.isEmpty()) {
			store.delete(documentId);
			return;
		}
		List<float[]> vectors = new ArrayList<>();
		for (int i = 0; i < chunks.size(); i += BATCH) {
			vectors.addAll(embeddings.embed(chunks.subList(i, Math.min(i + BATCH, chunks.size()))));
		}
		transaction.executeWithoutResult(
				status -> store.replace(documentId, text, embeddings.model(), chunks, vectors));
	}

	/** 색인 실패는 문서 처리 결과에 영향을 주지 않는다. 빠진 문서는 다음 질문 때 다시 색인한다. */
	public void indexQuietly(long documentId) {
		try {
			index(documentId);
		}
		catch (EmbeddingException | RuntimeException ex) {
			log.warn("문서 {} 색인 실패: {}", documentId, ex.getMessage());
		}
	}

	public synchronized void indexMissing() throws EmbeddingException {
		for (long id : store.unindexed(embeddings.model())) {
			index(id);
		}
	}

	public void remove(long documentId) {
		store.delete(documentId);
	}

}
