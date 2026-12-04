package com.project.assistant.llm;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 클라우드로 보내기 전에 번호와 메일 주소를 자리표시로 바꾸고, 응답에서 되돌린다.
 * 사람 이름과 주소는 규칙으로 가릴 수 없어 그대로 둔다. 한 번 만들어 한 요청에만 쓴다.
 */
public final class PiiMasker {

	private record Kind(String label, Pattern pattern) {
	}

	/** 앞에서 가린 것은 뒤의 규칙에 걸리지 않으므로 순서가 중요하다(전화번호를 계좌보다 먼저). */
	private static final List<Kind> KINDS = List.of(
			new Kind("주민번호", Pattern.compile("(?<!\\d)\\d{6}-[1-8]\\d{6}(?!\\d)")),
			new Kind("카드번호", Pattern.compile("(?<![\\d-])\\d{4}([- ])\\d{4}\\1\\d{4}\\1\\d{4}(?![\\d-])")),
			new Kind("메일", Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")),
			new Kind("전화", Pattern.compile(
					"(?<![\\d-])(?:\\+82[- ]?1\\d|01\\d|0[2-9]\\d?)[- .]?\\d{3,4}[- .]?\\d{4}(?![\\d-])")),
			new Kind("계좌", Pattern.compile(
					"(?<![\\d-])(?!\\d{4}-\\d{2}-\\d{2}(?![\\d-]))\\d{2,6}-\\d{2,6}-\\d{2,8}(?:-\\d{1,3})?(?![\\d-])")));

	private final Map<String, String> originals = new LinkedHashMap<>();

	private final Map<String, String> placeholders = new LinkedHashMap<>();

	public String mask(String text) {
		String result = text;
		for (Kind kind : KINDS) {
			Matcher matcher = kind.pattern().matcher(result);
			StringBuilder out = new StringBuilder();
			while (matcher.find()) {
				matcher.appendReplacement(out, Matcher.quoteReplacement(placeholder(kind.label(), matcher.group())));
			}
			matcher.appendTail(out);
			result = out.toString();
		}
		return result;
	}

	public String restore(String text) {
		String result = text;
		for (Map.Entry<String, String> entry : originals.entrySet()) {
			result = result.replace(entry.getKey(), entry.getValue());
		}
		return result;
	}

	/** 가린 값의 가짓수 */
	public int count() {
		return originals.size();
	}

	private String placeholder(String label, String value) {
		return placeholders.computeIfAbsent(value, v -> {
			long same = originals.keySet().stream().filter(k -> k.startsWith("[" + label)).count();
			String placeholder = "[" + label + (same + 1) + "]";
			originals.put(placeholder, v);
			return placeholder;
		});
	}

}
