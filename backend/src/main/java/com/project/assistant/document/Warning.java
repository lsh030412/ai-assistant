package com.project.assistant.document;

/** 처리 중 걸러낸 항목과 사유. 계약의 DocumentDetail.warnings 항목이다. */
public record Warning(String field, String reason) {
}
