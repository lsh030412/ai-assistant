package com.project.assistant.schedule;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import com.project.assistant.common.Zones;

/** .ics(iCalendar) 읽기·쓰기. 제목·시각·장소·설명만 다루며 참석자와 주최자는 읽지도 쓰지도 않는다. */
public final class IcsCodec {

	private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;

	private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");

	private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
		.withZone(ZoneOffset.UTC);

	public record Item(String uid, String title, OffsetDateTime start, OffsetDateTime end, boolean allDay,
			String location, String note) {
	}

	/** @param skipped 반복 일정이거나 읽을 수 없어 뺀 수 */
	public record Parsed(List<Item> items, int skipped) {
	}

	private record Property(Map<String, String> params, String value) {
	}

	private IcsCodec() {
	}

	// ---------------- 쓰기 ----------------

	public static String write(List<EventRow> events) {
		StringBuilder out = new StringBuilder();
		line(out, "BEGIN:VCALENDAR");
		line(out, "VERSION:2.0");
		line(out, "PRODID:-//ai-assistant//schedule//KO");
		String stamp = UTC.format(Instant.now());
		for (EventRow e : events) {
			line(out, "BEGIN:VEVENT");
			line(out, "UID:" + uid(e.id()));
			line(out, "DTSTAMP:" + stamp);
			if (e.allDay()) {
				line(out, "DTSTART;VALUE=DATE:" + DATE.format(date(e.start())));
				// iCalendar의 종일 끝날은 포함하지 않는 다음 날이다.
				line(out, "DTEND;VALUE=DATE:" + DATE.format(date(e.end() == null ? e.start() : e.end()).plusDays(1)));
			}
			else {
				line(out, "DTSTART:" + UTC.format(e.start().toInstant()));
				if (e.end() != null) {
					line(out, "DTEND:" + UTC.format(e.end().toInstant()));
				}
			}
			line(out, "SUMMARY:" + escape(e.title()));
			if (e.location() != null) {
				line(out, "LOCATION:" + escape(e.location()));
			}
			if (e.note() != null) {
				line(out, "DESCRIPTION:" + escape(e.note()));
			}
			line(out, "END:VEVENT");
		}
		line(out, "END:VCALENDAR");
		return out.toString();
	}

	public static String uid(long eventId) {
		return "event-" + eventId + "@ai-assistant";
	}

	private static LocalDate date(OffsetDateTime time) {
		return time.atZoneSameInstant(Zones.KST).toLocalDate();
	}

	private static String escape(String value) {
		return value.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r", "").replace("\n", "\\n");
	}

	/** 한 줄은 75바이트까지. 넘으면 글자를 자르지 않고 다음 줄(공백으로 시작)로 넘긴다. */
	private static void line(StringBuilder out, String text) {
		int bytes = 0;
		for (int i = 0; i < text.length();) {
			int point = text.codePointAt(i);
			int size = new String(Character.toChars(point)).getBytes(StandardCharsets.UTF_8).length;
			if (bytes + size > 75) {
				out.append("\r\n ");
				bytes = 1;
			}
			out.appendCodePoint(point);
			bytes += size;
			i += Character.charCount(point);
		}
		out.append("\r\n");
	}

	// ---------------- 읽기 ----------------

	/** @throws IllegalArgumentException iCalendar가 아닐 때 */
	public static Parsed parse(String text) {
		String unfolded = text.replace("\uFEFF", "").replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "");
		if (!unfolded.stripLeading().startsWith("BEGIN:VCALENDAR")) {
			throw new IllegalArgumentException("not a calendar");
		}
		List<Item> items = new ArrayList<>();
		int skipped = 0;
		Map<String, Property> event = null;
		int nested = 0;
		for (String line : unfolded.split("\n")) {
			if (line.equals("BEGIN:VEVENT")) {
				event = new HashMap<>();
				nested = 0;
			}
			else if (event == null) {
				continue;
			}
			else if (line.equals("END:VEVENT")) {
				Item item = item(event);
				if (item == null) {
					skipped++;
				}
				else {
					items.add(item);
				}
				event = null;
			}
			else if (line.startsWith("BEGIN:")) {
				// 알림(VALARM) 같은 안쪽 구성은 읽지 않는다.
				nested++;
			}
			else if (line.startsWith("END:")) {
				nested--;
			}
			else if (nested == 0) {
				property(line, event);
			}
		}
		return new Parsed(items, skipped);
	}

	private static void property(String line, Map<String, Property> event) {
		boolean quoted = false;
		int colon = -1;
		for (int i = 0; i < line.length() && colon < 0; i++) {
			char c = line.charAt(i);
			quoted ^= c == '"';
			if (c == ':' && !quoted) {
				colon = i;
			}
		}
		if (colon < 0) {
			return;
		}
		String[] head = line.substring(0, colon).split(";");
		Map<String, String> params = new HashMap<>();
		for (int i = 1; i < head.length; i++) {
			int equals = head[i].indexOf('=');
			if (equals > 0) {
				params.put(head[i].substring(0, equals).toUpperCase(java.util.Locale.ROOT),
						head[i].substring(equals + 1).replace("\"", ""));
			}
		}
		event.putIfAbsent(head[0].toUpperCase(java.util.Locale.ROOT), new Property(params, line.substring(colon + 1)));
	}

	private static Item item(Map<String, Property> event) {
		Property start = event.get("DTSTART");
		if (start == null || event.containsKey("RRULE") || event.containsKey("RECURRENCE-ID")) {
			return null;
		}
		try {
			boolean allDay = start.value().strip().length() == 8;
			OffsetDateTime from = time(start);
			Property end = event.get("DTEND");
			OffsetDateTime to = end == null ? null : time(end);
			if (to != null && allDay) {
				to = to.minusDays(1);
				if (!to.isAfter(from)) {
					to = null;
				}
			}
			if (to != null && to.isBefore(from)) {
				return null;
			}
			String title = text(event, "SUMMARY");
			String location = text(event, "LOCATION");
			String note = text(event, "DESCRIPTION");
			String uid = text(event, "UID");
			if (uid == null) {
				uid = "sha-" + hash(title + "|" + start.value() + "|" + (end == null ? "" : end.value()));
			}
			return new Item(uid, title == null ? "(제목 없음)" : title, from, to, allDay, location, note);
		}
		catch (DateTimeException ex) {
			return null;
		}
	}

	private static OffsetDateTime time(Property property) {
		String value = property.value().strip();
		if (value.length() == 8) {
			return LocalDate.parse(value, DATE).atStartOfDay(Zones.KST).toOffsetDateTime();
		}
		if (value.endsWith("Z")) {
			return LocalDateTime.parse(value.substring(0, value.length() - 1), LOCAL)
				.atZone(ZoneOffset.UTC)
				.withZoneSameInstant(Zones.KST)
				.toOffsetDateTime();
		}
		// 시간대를 적지 않았으면 한국 시간으로 본다.
		String zone = property.params().get("TZID");
		return LocalDateTime.parse(value, LOCAL)
			.atZone(zone == null ? Zones.KST : ZoneId.of(zone))
			.withZoneSameInstant(Zones.KST)
			.toOffsetDateTime();
	}

	private static String text(Map<String, Property> event, String name) {
		Property property = event.get(name);
		if (property == null) {
			return null;
		}
		String raw = property.value();
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < raw.length(); i++) {
			char c = raw.charAt(i);
			if (c == '\\' && i + 1 < raw.length()) {
				char next = raw.charAt(++i);
				out.append(next == 'n' || next == 'N' ? '\n' : next);
			}
			else {
				out.append(c);
			}
		}
		String result = out.toString().strip();
		return result.isEmpty() ? null : result;
	}

	private static String hash(String value) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
