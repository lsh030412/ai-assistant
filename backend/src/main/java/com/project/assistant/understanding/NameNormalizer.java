package com.project.assistant.understanding;

import java.util.Locale;

/** 거래처 표기 변형을 같은 키로 만든다: 법인 표기(㈜, (주), 주식회사, (유))와 공백·기호를 없애고 소문자로 맞춘다. */
public final class NameNormalizer {

	private NameNormalizer() {
	}

	public static String key(String name) {
		if (name == null) {
			return "";
		}
		String s = name.strip()
			.replace("㈜", "")
			.replace("㈲", "")
			.replace("(주)", "")
			.replace("（주）", "")
			.replace("(유)", "")
			.replace("주식회사", "")
			.replace("유한회사", "");
		return s.replaceAll("[\\s\\p{Punct}·ㆍ()（）\\[\\]]", "").toLowerCase(Locale.ROOT);
	}

}
