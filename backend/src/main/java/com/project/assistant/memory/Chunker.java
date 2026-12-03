package com.project.assistant.memory;

import java.util.ArrayList;
import java.util.List;

/** 원문을 겹치게 자른다. 조각은 원문의 부분 문자열 그대로다. */
public final class Chunker {

	static final int SIZE = 600;

	static final int OVERLAP = 100;

	/** 문서 하나에서 색인하는 조각의 상한(약 5만 자). 아주 큰 파일이 처리 줄을 막지 않게 한다. */
	static final int MAX_CHUNKS = 100;

	private Chunker() {
	}

	public static List<String> split(String text) {
		List<String> chunks = new ArrayList<>();
		if (text == null) {
			return chunks;
		}
		int start = 0;
		while (start < text.length() && chunks.size() < MAX_CHUNKS) {
			int end = boundary(text, Math.min(start + SIZE, text.length()));
			String chunk = text.substring(start, end);
			if (!chunk.isBlank()) {
				chunks.add(chunk);
			}
			if (end == text.length()) {
				break;
			}
			start = boundary(text, end - OVERLAP);
		}
		return chunks;
	}

	/** 이모지처럼 두 칸짜리 문자의 가운데는 자르지 않는다. */
	private static int boundary(String text, int index) {
		return index > 0 && index < text.length() && Character.isLowSurrogate(text.charAt(index)) ? index - 1 : index;
	}

}
