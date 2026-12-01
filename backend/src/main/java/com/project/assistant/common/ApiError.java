package com.project.assistant.common;

import java.util.Map;

/** 계약의 공통 오류 응답. */
public record ApiError(String code, String message, Map<String, Object> detail) {
}
