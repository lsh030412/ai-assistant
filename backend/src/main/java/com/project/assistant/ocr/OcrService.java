package com.project.assistant.ocr;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.project.assistant.llm.LlmLogStore;
import com.project.assistant.llm.ModelSettings;

/** OCR은 유료이므로 같은 이미지는 저장해 둔 결과를 쓴다. 일시 오류만 다시 시도한다. */
@Service
public class OcrService {

	private static final Logger log = LoggerFactory.getLogger(OcrService.class);

	private final OcrGateway gateway;

	private final JdbcTemplate jdbc;

	private final int maxAttempts;

	private final long backoffMs;

	private final ModelSettings settings;

	private final LlmLogStore logs;

	private final boolean localProvider;

	public OcrService(OcrGateway gateway, JdbcTemplate jdbc, ModelSettings settings, LlmLogStore logs,
			@Value("${app.ocr.provider:local}") String provider,
			@Value("${app.ocr.max-attempts}") int maxAttempts,
			@Value("${app.ocr.retry-backoff-ms}") long backoffMs) {
		this.settings = settings;
		this.logs = logs;
		this.gateway = gateway;
		this.jdbc = jdbc;
		this.localProvider = "local".equalsIgnoreCase(provider.strip());
		this.maxAttempts = Math.max(1, maxAttempts);
		this.backoffMs = backoffMs;
	}

	public String read(byte[] image, String format) throws OcrException {
		String hash = hash(image);
		List<String> cached = jdbc.queryForList("SELECT text FROM ocr_cache WHERE content_hash = ?", String.class, hash);
		if (!cached.isEmpty()) {
			return cached.get(0);
		}
		// 외부 CLOVA OCR을 쓰는 경우에만 로컬 모드에서 이미지 전송을 막는다.
		if (!localProvider && settings.mode().equals("local")) {
			throw new OcrException("로컬 모드에서는 이미지 글자를 읽지 않습니다(외부 OCR을 쓰기 때문). 모드를 바꾸고 다시 처리하세요.", false);
		}
		String location = localProvider ? "local" : "cloud";
		String model = localProvider ? "local-vision-ocr" : "clova-ocr";
		for (int attempt = 1;; attempt++) {
			try {
				String text = gateway.read(image, format);
				logs.add(location, model, "ocr", 0, true);
				jdbc.update("INSERT INTO ocr_cache (content_hash, text, created_at) VALUES (?, ?, ?) "
						+ "ON CONFLICT (content_hash) DO NOTHING", hash, text, OffsetDateTime.now());
				return text;
			}
			catch (OcrException ex) {
				logs.add(location, model, "ocr", 0, false);
				if (!ex.isRetryable() || attempt >= maxAttempts) {
					throw ex;
				}
				log.info("OCR 실패({}번째): {} 다시 시도", attempt, ex.getMessage());
				try {
					Thread.sleep(backoffMs * attempt);
				}
				catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					throw ex;
				}
			}
		}
	}

	private static String hash(byte[] content) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
