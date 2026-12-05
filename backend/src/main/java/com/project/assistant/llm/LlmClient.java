package com.project.assistant.llm;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 모든 모델 호출이 지나는 곳. 로컬/클라우드를 고르고, 클라우드로 보낼 때는 가리고, 호출마다 로그를 남긴다.
 * 클라우드는 무료 한도를 아끼려고 호출 사이 최소 간격을 두고, 한도·혼잡 때 간격을 늘려 재시도한다.
 */
@Component
public class LlmClient {

	private static final Logger log = LoggerFactory.getLogger(LlmClient.class);

	/** 이번 호출을 어디서 처리하는지. location은 cloud 또는 local. */
	public record Route(String location, String model) {

		public boolean local() {
			return location.equals("local");
		}

	}

	private final LlmGateway cloud;

	private final LocalLlmGateway local;

	private final ModelSettings settings;

	private final LlmLogStore logs;

	private final long minIntervalMs;

	private final int maxAttempts;

	private final long retryBackoffMs;

	private final Object cloudLock = new Object();

	private final Object localLock = new Object();

	private long lastCallAt;

	public LlmClient(LlmGateway cloud, LocalLlmGateway local, ModelSettings settings, LlmLogStore logs,
			@Value("${app.llm.min-interval-ms}") long minIntervalMs,
			@Value("${app.llm.max-attempts}") int maxAttempts,
			@Value("${app.llm.retry-backoff-ms}") long retryBackoffMs) {
		this.cloud = cloud;
		this.local = local;
		this.settings = settings;
		this.logs = logs;
		this.minIntervalMs = minIntervalMs;
		this.maxAttempts = Math.max(1, maxAttempts);
		this.retryBackoffMs = retryBackoffMs;
	}

	/** @param data 모델에 넣을 자료(지시문은 빼고). auto 모드에서 민감한지 이것으로 판정한다. */
	public Route route(String data) {
		String mode = settings.mode();
		boolean useLocal = mode.equals("local") || mode.equals("auto") && SensitivityClassifier.sensitive(data);
		return useLocal ? new Route("local", local.model()) : new Route("cloud", cloud.model());
	}

	public String complete(String purpose, String system, String user) throws LlmException {
		return complete(route(user), purpose, system, user);
	}

	/** 로컬이 필요한 호출은 실패해도 클라우드로 대신 보내지 않는다. */
	public String complete(Route route, String purpose, String system, String user) throws LlmException {
		return complete(route, purpose, system, user, null);
	}

	/** @param localSchema 로컬 모델의 답 모양을 강제할 JSON 스키마. 클라우드 호출에는 쓰지 않는다. */
	public String complete(Route route, String purpose, String system, String user, String localSchema)
			throws LlmException {
		if (route.local()) {
			synchronized (localLock) {
				return attempt(route, purpose, system, user, localSchema, 0, Math.min(2, maxAttempts), 0);
			}
		}
		PiiMasker masker = new PiiMasker();
		String maskedSystem = masker.mask(system);
		String maskedUser = masker.mask(user);
		synchronized (cloudLock) {
			return masker.restore(
					attempt(route, purpose, maskedSystem, maskedUser, null, masker.count(), maxAttempts, minIntervalMs));
		}
	}

	/** 다시 시도할 만한 실패는 간격을 늘려 attempts번까지 시도한다. 시도마다 로그를 남긴다. */
	private String attempt(Route route, String purpose, String system, String user, String localSchema, int masked,
			int attempts, long interval) throws LlmException {
		LlmException last = null;
		for (int attempt = 1; attempt <= attempts; attempt++) {
			if (!route.local()) {
				sleep(Math.max(0, lastCallAt + interval - System.currentTimeMillis()));
				lastCallAt = System.currentTimeMillis();
			}
			try {
				String reply = !route.local() ? cloud.complete(system, user)
						: localSchema == null ? local.complete(system, user) : local.complete(system, user, localSchema);
				logs.add(route.location(), route.model(), purpose, masked, true);
				return reply;
			}
			catch (LlmException ex) {
				logs.add(route.location(), route.model(), purpose, masked, false);
				last = ex;
				if (!ex.retryable() || attempt == attempts) {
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
