package com.project.assistant.input;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 카카오톡 PC 내보내기 txt를 날짜·발화자·내용으로 나눈다.
 * 샘플은 실제 내보내기 파일과 대조하지 않았다. 실제 파일에서 형식이 다르면 여기를 고친다.
 */
final class KakaoTxtParser {

	static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	private static final Pattern ROOM = Pattern.compile("^(.+?)\\s*님과 카카오톡 대화\\s*$");

	private static final Pattern DATE_LINE = Pattern.compile("^-+\\s*(\\d{4})년 (\\d{1,2})월 (\\d{1,2})일.*-+\\s*$");

	private static final Pattern MESSAGE = Pattern.compile("^\\[(.+?)\\] \\[(오전|오후) (\\d{1,2}):(\\d{2})\\] (.*)$");

	record Result(String room, OffsetDateTime lastMessageAt, int messageCount) {
	}

	private KakaoTxtParser() {
	}

	static Result parse(String text) throws InputReadException {
		String[] lines = text.split("\\R", -1);
		String room = null;
		Matcher first = ROOM.matcher(lines[0].strip());
		if (first.matches()) {
			room = first.group(1);
		}
		LocalDate date = null;
		LocalDateTime last = null;
		int count = 0;
		for (String line : lines) {
			Matcher d = DATE_LINE.matcher(line.strip());
			if (d.matches()) {
				try {
					date = LocalDate.of(Integer.parseInt(d.group(1)), Integer.parseInt(d.group(2)),
							Integer.parseInt(d.group(3)));
				}
				catch (DateTimeException ex) {
					throw new InputReadException("카카오톡 대화의 날짜를 읽지 못했습니다: " + line.strip(), ex);
				}
				continue;
			}
			Matcher m = MESSAGE.matcher(line);
			if (m.matches()) {
				count++;
				int hour = Integer.parseInt(m.group(3)) % 12;
				if ("오후".equals(m.group(2))) {
					hour += 12;
				}
				int minute = Integer.parseInt(m.group(4));
				if (date != null && minute < 60) {
					last = date.atTime(hour, minute);
				}
			}
		}
		if (count == 0) {
			throw new InputReadException("카카오톡 대화 형식이 아닙니다. 메시지 줄을 찾지 못했습니다.");
		}
		return new Result(room, last == null ? null : last.atZone(ZONE).toOffsetDateTime(), count);
	}

}
