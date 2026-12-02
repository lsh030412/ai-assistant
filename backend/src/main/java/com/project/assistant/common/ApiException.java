package com.project.assistant.common;

import org.springframework.http.HttpStatus;

/** 계약의 오류 코드와 함께 돌려줄 오류. 메시지는 사용자에게 그대로 보여도 되는 문장이다. */
public class ApiException extends RuntimeException {

	private final HttpStatus status;

	private final String code;

	public ApiException(HttpStatus status, String code, String message) {
		super(message);
		this.status = status;
		this.code = code;
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return code;
	}

}
