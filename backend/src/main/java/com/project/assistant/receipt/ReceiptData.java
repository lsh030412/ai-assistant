package com.project.assistant.receipt;

import java.time.LocalDate;
import java.util.List;

/** 영수증 필드. 읽지 못한 값은 null이다. */
public record ReceiptData(String vendor, LocalDate date, Long total, List<Item> items) {

	public record Item(String name, Long quantity, Long price) {
	}

}
