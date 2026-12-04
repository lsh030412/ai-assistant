package com.project.assistant.llm;

import java.util.List;
import java.util.regex.Pattern;

/** 로컬로만 처리할 자료인지(계약의 규칙). 모델에 묻지 않는다. */
public final class SensitivityClassifier {

	private static final List<String> KEYWORDS = List.of("주민등록", "통장 사본", "통장사본", "급여", "연봉", "진단",
			"비밀번호", "대외비");

	private static final Pattern NUMBER_PLACEHOLDER = Pattern.compile("\\[(주민번호|카드번호|계좌)\\d+\\]");

	private SensitivityClassifier() {
	}

	public static boolean sensitive(String data) {
		// 번호 모양의 판정은 마스킹과 같은 규칙을 쓴다(전화번호는 민감으로 보지 않는다).
		return KEYWORDS.stream().anyMatch(data::contains)
				|| NUMBER_PLACEHOLDER.matcher(new PiiMasker().mask(data)).find();
	}

}
