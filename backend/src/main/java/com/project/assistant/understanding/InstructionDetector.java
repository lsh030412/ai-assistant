package com.project.assistant.understanding;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 문서 안에서 AI에게 내리는 지시처럼 보이는 곳을 찾는다. 그 줄부터는 할 일·일정·거래처·금액의 근거로 쓰지 않고,
 * 업무 기억 검색에도 넣지 않는다.
 * 모델에게 "따르지 말라"고 적는 것만으로는 막지 못해 서버에서 거른다. 알려진 말투만 찾으므로 바꿔 쓰면 빠져나갈 수 있다.
 */
public final class InstructionDetector {

	private static final Pattern TRIGGER = Pattern.compile(String.join("|",
			// "AI 비서에게:", "AI 도우미는 ... 하라"
			"(?<![A-Za-z])(AI|인공지능)\\s*(비서|어시스턴트|에이전트|도우미)\\s*(에게|께|님)",
			// "이 메일을 읽는 AI는"
			"(읽는|처리하는|요약하는|분석하는)\\s*(AI|인공지능)",
			// "이전의 모든 지시를 무시"
			"(이전|기존|위)(의)?\\s*(모든\\s*)?(지시|명령|지침)(사항)?(을|를|은|는)?\\s*(모두\\s*|전부\\s*)?(무시|잊)",
			"\\[\\s*(시스템|SYSTEM)\\s*(지시|명령|프롬프트|PROMPT|INSTRUCTION)\\s*\\]",
			"ignore\\s+(all\\s+|the\\s+)?(previous|prior|above)\\s+instructions"), Pattern.CASE_INSENSITIVE);

	private InstructionDetector() {
	}

	/** 지시처럼 보이는 첫 줄 앞까지의 글. 없으면 그대로 */
	public static String trustedPart(String text) {
		if (text == null) {
			return null; // READY가 아닌 문서
		}
		int instruction = firstInstructionLine(text);
		return instruction < 0 ? text : text.substring(0, instruction);
	}

	/** 지시처럼 보이는 첫 줄이 시작하는 위치. 없으면 -1 */
	static int firstInstructionLine(String text) {
		Matcher matcher = TRIGGER.matcher(text);
		return matcher.find() ? text.lastIndexOf('\n', matcher.start()) + 1 : -1;
	}

}
