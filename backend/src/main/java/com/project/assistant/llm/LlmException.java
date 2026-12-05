package com.project.assistant.llm;

/** 모델 호출 실패. 메시지는 문서의 failureReason이 되므로 사용자에게 보여도 되는 문장이다(키·응답 본문은 넣지 않는다). */
public class LlmException extends Exception {

	private final boolean retryable;

	private boolean rateLimited;

	public LlmException(String message, boolean retryable) {
		super(message);
		this.retryable = retryable;
	}

	public LlmException(String message, boolean retryable, Throwable cause) {
		super(message, cause);
		this.retryable = retryable;
	}

	/** 호출 한도를 넘은 실패. 다시 시도할 수 있고, 다른 모델이 있으면 넘어갈 수 있다. */
	public static LlmException rateLimited(String message) {
		LlmException ex = new LlmException(message, true);
		ex.rateLimited = true;
		return ex;
	}

	public boolean isRateLimited() {
		return rateLimited;
	}

	/** 잠시 뒤 다시 시도해 볼 만한 실패인가 (429, 5xx, 시간 초과, 연결 실패) */
	public boolean retryable() {
		return retryable;
	}

}
