package com.project.assistant.input;

/** 파일을 읽지 못했다. 메시지는 문서의 failureReason이 되므로 사용자에게 보여도 되는 문장이다. */
public class InputReadException extends Exception {

	public InputReadException(String message) {
		super(message);
	}

	public InputReadException(String message, Throwable cause) {
		super(message, cause);
	}

}
