package com.project.assistant.understanding;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.project.assistant.document.Document;
import com.project.assistant.document.Warning;
import com.project.assistant.llm.LlmCache;
import com.project.assistant.llm.LlmClient;
import com.project.assistant.llm.LlmException;
import com.project.assistant.understanding.OutputValidator.InvalidOutputException;

import tools.jackson.databind.json.JsonMapper;

/** 문서 본문을 읽어 분류·요약·추출 결과를 만든다. 결과 저장은 호출한 쪽이 한다. */
@Service
public class UnderstandingService {

	private static final Logger log = LoggerFactory.getLogger(UnderstandingService.class);

	private static final int KNOWN_COMPANIES_IN_PROMPT = 50;

	/** 분석에 실패했다. 메시지는 문서의 failureReason이 된다. */
	public static class UnderstandingException extends Exception {

		UnderstandingException(String message, Throwable cause) {
			super(message, cause);
		}

	}

	private final LlmClient client;

	private final LlmCache cache;

	private final ExtractionStore store;

	private final OutputValidator validator;

	private final int maxInputChars;

	private final double evidenceSimilarity;

	private final boolean crossCheck;

	private final JsonMapper json;

	public UnderstandingService(LlmClient client, LlmCache cache, ExtractionStore store, JsonMapper json,
			@Value("${app.understanding.max-input-chars}") int maxInputChars,
			@Value("${app.understanding.evidence-similarity}") double evidenceSimilarity,
			@Value("${app.understanding.cross-check:false}") boolean crossCheck) {
		this.crossCheck = crossCheck;
		this.json = json;
		this.client = client;
		this.cache = cache;
		this.store = store;
		this.validator = new OutputValidator(json);
		this.maxInputChars = maxInputChars;
		this.evidenceSimilarity = evidenceSimilarity;
	}

	/** 이 문서를 어디서 처리할지. 본문·제목·보낸 사람과 덧붙일 말투 예시를 보고 정한다. */
	public LlmClient.Route route(Document document, String rawText, String styleSection) {
		return client.route(document.getTitle() + "\n" + document.getSender() + "\n" + rawText + "\n" + styleSection);
	}

	public Understanding understand(Document document, String rawText, String styleSection, LlmClient.Route route)
			throws UnderstandingException {
		List<Warning> warnings = new ArrayList<>();
		String text = rawText;
		if (text.length() > maxInputChars) {
			text = text.substring(0, maxInputChars);
			warnings.add(new Warning("rawText", "본문이 길어 앞 " + maxInputChars + "자만 분석했습니다."));
		}
		EvidenceMatcher evidence = new EvidenceMatcher(text, evidenceSimilarity);
		OffsetDateTime base = document.getReceivedAt() != null ? document.getReceivedAt() : document.getCreatedAt();
		String system = PromptBuilder.system(store.knownCompanies(KNOWN_COMPANIES_IN_PROMPT)) + styleSection;
		String model = route.model();

		String firstUser = PromptBuilder.user(document.getFileType(), base, document.getTitle(), document.getSender(),
				text, null);
		String firstKey = LlmCache.keyOf(model, system, firstUser);
		Optional<String> cached = cache.find(firstKey);
		if (cached.isPresent()) {
			try {
				return crossChecked(validator.validate(cached.get(), evidence, warnings), route, firstUser);
			}
			catch (InvalidOutputException ex) {
				log.warn("캐시된 응답이 검증을 통과하지 못해 다시 요청합니다: {}", ex.getMessage());
			}
		}

		String hint = null;
		InvalidOutputException lastInvalid = null;
		for (int attempt = 1; attempt <= 2; attempt++) {
			String user = hint == null ? firstUser
					: PromptBuilder.user(document.getFileType(), base, document.getTitle(), document.getSender(), text,
							hint);
			String raw;
			try {
				raw = client.complete(route, "understanding", system, user);
			}
			catch (LlmException ex) {
				throw new UnderstandingException(ex.getMessage(), ex);
			}
			try {
				Understanding result = validator.validate(raw, evidence, warnings);
				cache.put(firstKey, model, raw);
				return crossChecked(result, route, firstUser);
			}
			catch (InvalidOutputException ex) {
				lastInvalid = ex;
				hint = ex.getMessage();
				log.info("모델 출력 검증 실패({}번째): {}", attempt, ex.getMessage());
			}
		}
		throw new UnderstandingException("모델 출력 형식이 올바르지 않습니다: " + lastInvalid.getMessage(), lastInvalid);
	}


	/** 분류를 다른 질문으로 한 번 더 물어, 답이 다르면 확신도를 낮춰 확인 필요로 만든다. 재확인 실패는 무시한다. */
	private Understanding crossChecked(Understanding result, LlmClient.Route route, String user) {
		if (!crossCheck) {
			return result;
		}
		String system = PromptBuilder.categoryCheckSystem();
		String model = route.model();
		String key = LlmCache.keyOf(model, system, user);
		String second = null;
		try {
			Optional<String> cached = cache.find(key);
			String raw = cached.isPresent() ? cached.get() : client.complete(route, "category-check", system, user);
			var node = json.readTree(raw.strip().replaceAll("^```(json)?|```$", "").strip());
			String category = node.path("category").isString() ? node.path("category").asString() : null;
			if (category != null && OutputValidator.CATEGORIES.contains(category)) {
				second = category;
				if (cached.isEmpty()) {
					cache.put(key, model, raw);
				}
			}
		}
		catch (LlmException | RuntimeException ex) {
			log.info("분류 재확인을 하지 못했습니다: {}", ex.getMessage());
		}
		if (second == null || second.equals(result.category())) {
			return result;
		}
		List<Warning> warnings = new ArrayList<>(result.warnings());
		warnings.add(new Warning("category", "분류를 다시 물었더니 '" + second + "'라고 답했습니다. 확인이 필요합니다."));
		float confidence = Math.min(result.confidence(), OutputValidator.AMBIGUOUS_CONFIDENCE);
		return new Understanding(result.category(), confidence, result.summary(), result.tasks(), result.events(),
				result.companies(), result.amounts(), warnings, result.needsReply(), result.replyDraft(), result.receipt());
	}

}
