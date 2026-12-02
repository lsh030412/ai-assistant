package com.project.assistant.llm;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 무료 한도를 아끼며 모델을 부른다: 호출 사이 최소 간격, 한도·혼잡 때 간격을 늘려 재시도. */
@Component
public class LlmClient {

	private static final Logger log = LoggerFactory.getLogger(LlmClient.class);

	private final LlmGateway gateway;

	private final long minIntervalMs;

	private final int maxAttempts;

	private final long retryBackoffMs;

	private long lastCallAt;

	public LlmClient(LlmGateway gateway, @Value("${app.llm.min-interval-ms}") long minIntervalMs,
			@Value("${app.llm.max-attempts}") int maxAttempts,
			@Value("${app.llm.retry-backoff-ms}") long retryBackoffMs) {
		this.gateway = gateway;
		this.minIntervalMs = minIntervalMs;
		this.maxAttempts = Math.max(1, maxAttempts);
		this.retryBackoffMs = retryBackoffMs;
	}

	public String model() {
		return gateway.model();
	}

	public String location() {
		return gateway.location();
	}

	/** 한 번의 요청. 다시 시도할 만한 실패는 간격을 늘려 maxAttempts번까지 시도한다. */
	public synchronized String complete(String system, String user) throws LlmException {
		LlmException last = null;
		for (int attempt = 1; attempt <= maxAttempts; attempt++) {
			sleep(Math.max(0, lastCallAt + minIntervalMs - System.currentTimeMillis()));
			try {
				lastCallAt = System.currentTimeMillis();
				return gateway.complete(system, user);
			}
			catch (LlmException ex) {
				last = ex;
				if (!ex.retryable() || attempt == maxAttempts) {
					throw ex;
				}
				log.info("모델 호출 실패({}번째): {} — 잠시 뒤 다시 시도", attempt, ex.getMessage());
				sleep(retryBackoffMs * attempt);
			}
		}
		throw last;
	}

	private static void sleep(long ms) throws RuntimeException {
		if (ms <= 0) {
			return;
		}
		try {
			Thread.sleep(ms);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("모델 호출 대기가 중단되었습니다.", ex);
		}
	}

}
