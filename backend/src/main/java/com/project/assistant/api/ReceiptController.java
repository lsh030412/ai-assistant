package com.project.assistant.api;

import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.project.assistant.common.ApiException;
import com.project.assistant.document.Warning;
import com.project.assistant.receipt.ReceiptData;
import com.project.assistant.receipt.ReceiptStore;

/** 계약의 receipts 태그. 경비 등록(승인)은 단계 4. */
@RestController
public class ReceiptController {

	/** 계약의 Receipt */
	public record ReceiptDto(long id, String status, long sourceDocumentId, String vendor, LocalDate date, Long total,
			List<ReceiptData.Item> items, List<Warning> warnings) {
	}

	public record ReceiptList(List<ReceiptDto> items, long total) {
	}

	/** 계약의 ReceiptUpdate */
	public record ReceiptUpdate(String vendor, LocalDate date, Long total, List<ReceiptData.Item> items) {
	}

	private final ReceiptStore store;

	public ReceiptController(ReceiptStore store) {
		this.store = store;
	}

	@GetMapping("/api/receipts")
	public ReceiptList list() {
		List<ReceiptDto> items = store.list().stream().map(ReceiptController::dto).toList();
		return new ReceiptList(items, items.size());
	}

	@GetMapping("/api/receipts/{id}")
	public ReceiptDto get(@PathVariable long id) {
		return dto(find(id));
	}

	@PutMapping("/api/receipts/{id}")
	public ReceiptDto update(@PathVariable long id, @RequestBody ReceiptUpdate body) {
		find(id);
		List<ReceiptData.Item> items = body.items() == null ? List.of() : body.items();
		if (negative(body.total()) || items.stream()
			.anyMatch(i -> i == null || i.name() == null || i.name().isBlank() || negative(i.quantity())
					|| negative(i.price()))) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RECEIPT", "품목 이름은 비울 수 없고 금액과 수량은 0 이상이어야 합니다.");
		}
		String vendor = body.vendor() == null || body.vendor().isBlank() ? null : body.vendor().strip();
		if (!store.update(id, new ReceiptData(vendor, body.date(), body.total(), items))) {
			throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "확인 대기(PENDING) 상태의 영수증만 고칠 수 있습니다.");
		}
		return dto(find(id));
	}

	private static boolean negative(Long value) {
		return value != null && value < 0;
	}

	private ReceiptStore.Row find(long id) {
		return store.find(id)
			.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "영수증을 찾을 수 없습니다."));
	}

	private static ReceiptDto dto(ReceiptStore.Row row) {
		ReceiptData d = row.data();
		return new ReceiptDto(row.id(), row.status(), row.sourceDocumentId(), d.vendor(), d.date(), d.total(),
				d.items(), ReceiptStore.validate(d));
	}

}
