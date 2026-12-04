package com.project.assistant.common;

import java.util.regex.Pattern;

/** 주민번호·카드번호·계좌번호 모양을 가린다. */
public final class Sensitive {

	private static final Pattern PATTERN = Pattern.compile("\\b\\d{6}-\\d{7}\\b|\\b\\d{4}(-\\d{4}){3}\\b"
			+ "|\\b(?!01\\d-)\\d{2,6}-\\d{2,6}-\\d{2,8}(?<!\\d{4}-\\d{2}-\\d{2})\\b");

	private Sensitive() {
	}

	public static String mask(String text) {
		return PATTERN.matcher(text).replaceAll("[확인 필요]");
	}

}
