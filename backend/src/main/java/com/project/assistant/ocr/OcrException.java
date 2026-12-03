package com.project.assistant.ocr;

/** 글자 읽기 실패. 메시지는 문서의 failureReason이 되므로 키·주소·응답 본문을 넣지 않는다. */
public class OcrException extends Exception {

	private final boolean retryable;

	public OcrException(String message, boolean retryable) {
		super(message);
		this.retryable = retryable;
	}

	public OcrException(String message, boolean retryable, Throwable cause) {
		super(message, cause);
		this.retryable = retryable;
	}

	public boolean isRetryable() {
		return retryable;
	}

}
