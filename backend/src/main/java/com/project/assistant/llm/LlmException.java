package com.project.assistant.llm;

/** 모델 호출 실패. 메시지는 문서의 failureReason이 되므로 사용자에게 보여도 되는 문장이다(키·응답 본문은 넣지 않는다). */
public class LlmException extends Exception {

	private final boolean retryable;

	public LlmException(String message, boolean retryable) {
		super(message);
		this.retryable = retryable;
	}

	public LlmException(String message, boolean retryable, Throwable cause) {
		super(message, cause);
		this.retryable = retryable;
	}

	/** 잠시 뒤 다시 시도해 볼 만한 실패인가 (429, 5xx, 시간 초과, 연결 실패) */
	public boolean retryable() {
		return retryable;
	}

}
