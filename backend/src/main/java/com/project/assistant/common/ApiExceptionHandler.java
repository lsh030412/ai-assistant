package com.project.assistant.common;

import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** 모든 오류를 {@link ApiError} 형태로 돌려준다. 예외의 내부 메시지는 응답에 넣지 않는다. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

	/** Spring MVC가 던지는 표준 예외 (없는 경로, 지원하지 않는 메서드, 잘못된 요청 등). */
	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
			HttpStatusCode statusCode, WebRequest request) {
		return super.handleExceptionInternal(ex, toApiError(statusCode), headers, statusCode, request);
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> handleUnexpected(Exception ex) {
		logger.error("처리되지 않은 예외", ex);
		HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
		return ResponseEntity.status(status).body(toApiError(status));
	}

	private static ApiError toApiError(HttpStatusCode statusCode) {
		HttpStatus status = HttpStatus.valueOf(statusCode.value());
		String message;
		if (status == HttpStatus.NOT_FOUND) {
			message = "요청한 항목을 찾을 수 없습니다.";
		}
		else if (status.is5xxServerError()) {
			message = "서버 오류가 발생했습니다.";
		}
		else {
			message = "요청을 처리할 수 없습니다.";
		}
		return new ApiError(status.name(), message, Map.of());
	}

}
