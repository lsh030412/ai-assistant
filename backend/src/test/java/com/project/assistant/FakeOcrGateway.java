package com.project.assistant;

import java.util.concurrent.atomic.AtomicInteger;

import com.project.assistant.ocr.OcrException;
import com.project.assistant.ocr.OcrGateway;

/** 테스트용 가짜 OCR. 외부 호출을 하지 않고 정해 둔 글자를 돌려준다. */
public class FakeOcrGateway implements OcrGateway {

	@FunctionalInterface
	public interface Handler {

		String respond() throws OcrException;

	}

	private volatile Handler handler = () -> "";

	private final AtomicInteger calls = new AtomicInteger();

	public void respondWith(Handler handler) {
		this.handler = handler;
	}

	public void reset() {
		this.handler = () -> "";
		calls.set(0);
	}

	public int calls() {
		return calls.get();
	}

	@Override
	public String read(byte[] image, String format) throws OcrException {
		calls.incrementAndGet();
		return handler.respond();
	}

}
