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

/** OCR은 유료이므로 같은 이미지는 저장해 둔 결과를 쓴다. 일시 오류만 다시 시도한다. */
@Service
public class OcrService {

	private static final Logger log = LoggerFactory.getLogger(OcrService.class);

	private final OcrGateway gateway;

	private final JdbcTemplate jdbc;

	private final int maxAttempts;

	private final long backoffMs;

	public OcrService(OcrGateway gateway, JdbcTemplate jdbc, @Value("${app.ocr.max-attempts}") int maxAttempts,
			@Value("${app.ocr.retry-backoff-ms}") long backoffMs) {
		this.gateway = gateway;
		this.jdbc = jdbc;
		this.maxAttempts = Math.max(1, maxAttempts);
		this.backoffMs = backoffMs;
	}

	public String read(byte[] image, String format) throws OcrException {
		String hash = hash(image);
		List<String> cached = jdbc.queryForList("SELECT text FROM ocr_cache WHERE content_hash = ?", String.class, hash);
		if (!cached.isEmpty()) {
			return cached.get(0);
		}
		for (int attempt = 1;; attempt++) {
			try {
				String text = gateway.read(image, format);
				jdbc.update("INSERT INTO ocr_cache (content_hash, text, created_at) VALUES (?, ?, ?) "
						+ "ON CONFLICT (content_hash) DO NOTHING", hash, text, OffsetDateTime.now());
				return text;
			}
			catch (OcrException ex) {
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
