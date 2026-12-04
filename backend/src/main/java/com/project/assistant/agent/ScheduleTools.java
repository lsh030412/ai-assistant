package com.project.assistant.agent;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.project.assistant.api.ScheduleDtos;
import com.project.assistant.calendar.CalendarSync;
import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;
import com.project.assistant.schedule.EventRow;
import com.project.assistant.schedule.ScheduleRules;
import com.project.assistant.schedule.ScheduleService;
import com.project.assistant.schedule.ScheduleStore;

import tools.jackson.databind.JsonNode;

/** 일정 도구 4개. 삭제와 초대는 없다. 계획을 승인한 추가·수정은 구글에도 바로 쓴다. */
@Component
class ScheduleTools {

	private static final int MAX_LISTED = 20;

	private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("M월 d일 HH:mm");

	private final ScheduleService schedule;

	private final ScheduleStore store;

	private final CalendarSync google;

	ScheduleTools(ScheduleService schedule, ScheduleStore store, CalendarSync google) {
		this.google = google;
		this.schedule = schedule;
		this.store = store;
	}

	// ---------------- 계획 검증 ----------------

	/** 일정 도구의 인자를 확인해 필요한 값만 남긴다. 모르는 도구나 잘못된 값이면 null. */
	static Map<String, Object> arguments(String tool, JsonNode raw) {
		Map<String, Object> args = new LinkedHashMap<>();
		try {
			switch (tool) {
				case "listEvents" -> {
					LocalDate from = LocalDate.parse(required(raw, "from"));
					LocalDate to = LocalDate.parse(required(raw, "to"));
					if (to.isBefore(from)) {
						return null;
					}
					args.put("from", from.toString());
					args.put("to", to.toString());
				}
				case "createEvent" -> {
					args.put("title", required(raw, "title"));
					boolean allDay = raw.path("allDay").asBoolean(false) || required(raw, "start").length() == 10;
					args.put("start", time(required(raw, "start")).toString());
					if (text(raw, "end") != null) {
						args.put("end", time(text(raw, "end")).toString());
					}
					args.put("allDay", allDay);
					copy(raw, args, "location");
				}
				case "updateEvent" -> {
					args.put("titleContains", required(raw, "titleContains"));
					if (text(raw, "date") != null) {
						args.put("date", LocalDate.parse(text(raw, "date")).toString());
					}
					for (String field : List.of("start", "end")) {
						if (text(raw, field) != null) {
							args.put(field, time(text(raw, field)).toString());
						}
					}
					copy(raw, args, "title");
					copy(raw, args, "location");
					// 바꿀 것이 없으면 잘못된 계획이다.
					if (!(args.containsKey("start") || args.containsKey("end") || args.containsKey("title")
							|| args.containsKey("location"))) {
						return null;
					}
				}
				case "findFreeSlots" -> {
					if (!raw.path("minutes").isIntegralNumber()) {
						return null;
					}
					args.put("minutes", raw.path("minutes").asInt());
					for (String field : List.of("from", "to")) {
						if (text(raw, field) != null) {
							args.put(field, LocalDate.parse(text(raw, field)).toString());
						}
					}
				}
				default -> {
					return null;
				}
			}
		}
		catch (DateTimeParseException | IllegalArgumentException ex) {
			return null;
		}
		return args;
	}

	// ---------------- 실행 ----------------

	Plan.Result list(Map<String, Object> args) {
		OffsetDateTime from = startOfDay(LocalDate.parse((String) args.get("from")));
		OffsetDateTime to = startOfDay(LocalDate.parse((String) args.get("to")).plusDays(1));
		List<EventRow> found = schedule.events(from.toString(), to.toString());
		return events("일정 " + found.size() + "건", found.stream().limit(MAX_LISTED).toList());
	}

	Plan.Result create(Map<String, Object> args) throws ToolException {
		EventRow made;
		try {
			made = schedule.create(new ScheduleService.EventInput((String) args.get("title"), at(args, "start"),
					at(args, "end"), (Boolean) args.get("allDay"), (String) args.get("location"), null));
		}
		catch (ApiException ex) {
			throw new ToolException(ex.getMessage());
		}
		google.push(made.id());
		made = store.event(made.id()).orElseThrow();
		return events("일정을 추가했습니다." + warning(made), List.of(made));
	}

	/** 플래너는 id를 모르므로 제목 일부(와 날짜)로 찾고, 하나만 맞을 때만 고친다. */
	Plan.Result update(Map<String, Object> args) throws ToolException {
		String part = ((String) args.get("titleContains")).toLowerCase(java.util.Locale.ROOT);
		String date = (String) args.get("date");
		OffsetDateTime today = startOfDay(LocalDate.now(Zones.KST));
		List<EventRow> matches = store.registeredEvents()
			.stream()
			.filter(e -> !e.origin().equals("google"))
			.filter(e -> e.title().toLowerCase(java.util.Locale.ROOT).contains(part))
			.filter(e -> date == null ? e.effectiveEnd().isAfter(today)
					: e.start().toLocalDate().toString().equals(date))
			.toList();
		if (matches.size() != 1) {
			throw new ToolException(matches.isEmpty() ? "고칠 일정을 찾지 못했습니다. 구글에서 가져온 일정은 고칠 수 없습니다."
					: "맞는 일정이 " + matches.size() + "건이라 고치지 않았습니다. 일정 화면에서 고쳐 주세요.");
		}
		EventRow e = matches.get(0);
		OffsetDateTime start = args.containsKey("start") ? at(args, "start") : e.start();
		OffsetDateTime end = at(args, "end");
		// 시작만 바꾸면 길이를 유지한다.
		if (end == null && e.end() != null) {
			end = start.plus(Duration.between(e.start(), e.end()));
		}
		EventRow changed;
		try {
			changed = schedule.update(e.id(), new ScheduleService.EventInput(
					(String) args.getOrDefault("title", e.title()), start, end, e.allDay() && start.toLocalTime().equals(java.time.LocalTime.MIDNIGHT),
					(String) args.getOrDefault("location", e.location()), e.note()));
		}
		catch (ApiException ex) {
			throw new ToolException(ex.getMessage());
		}
		google.push(changed.id());
		changed = store.event(changed.id()).orElseThrow();
		return events("일정을 고쳤습니다." + warning(changed), List.of(changed));
	}

	Plan.Result freeSlots(Map<String, Object> args) throws ToolException {
		OffsetDateTime now = OffsetDateTime.now(Zones.KST).withSecond(0).withNano(0);
		OffsetDateTime from = args.containsKey("from") ? startOfDay(LocalDate.parse((String) args.get("from"))) : now;
		if (from.isBefore(now)) {
			from = now;
		}
		OffsetDateTime to = args.containsKey("to") ? startOfDay(LocalDate.parse((String) args.get("to")).plusDays(1))
				: null;
		try {
			List<ScheduleRules.Slot> slots = schedule.freeSlots(((Number) args.get("minutes")).intValue(), from, to);
			String first = slots.isEmpty() ? "" : " 가장 이른 시간은 " + SHOWN.format(slots.get(0).start()) + "부터입니다.";
			return new Plan.Result("빈 시간 " + slots.size() + "곳." + first, null, null, null, null, null, slots);
		}
		catch (ApiException ex) {
			throw new ToolException(ex.getMessage());
		}
	}

	private Plan.Result events(String summary, List<EventRow> rows) {
		List<EventRow> registered = store.registeredEvents();
		return new Plan.Result(summary, null, null, null, null,
				rows.stream().map(e -> ScheduleDtos.event(e, registered)).toList(), null);
	}

	private String warning(EventRow event) {
		int count = ScheduleRules.conflicts(event, store.registeredEvents()).size();
		return count == 0 ? "" : " 겹치는 일정이 " + count + "건 있습니다.";
	}

	private static OffsetDateTime at(Map<String, Object> args, String field) {
		return args.get(field) == null ? null : OffsetDateTime.parse((String) args.get(field));
	}

	private static OffsetDateTime startOfDay(LocalDate day) {
		return day.atStartOfDay(Zones.KST).toOffsetDateTime();
	}

	/** 날짜만, 시간대 없는 시각, 시간대 있는 시각을 받는다. 시간대가 없으면 한국 시간. */
	private static OffsetDateTime time(String value) {
		if (value.length() == 10) {
			return startOfDay(LocalDate.parse(value));
		}
		if (value.matches(".*(Z|[+-]\\d{2}:\\d{2})$")) {
			return OffsetDateTime.parse(value).atZoneSameInstant(Zones.KST).toOffsetDateTime();
		}
		return LocalDateTime.parse(value).atZone(Zones.KST).toOffsetDateTime();
	}

	private static String text(JsonNode node, String field) {
		String value = node.path(field).isString() ? node.path(field).asString().strip() : "";
		return value.isEmpty() || value.length() > 200 ? null : value;
	}

	private static String required(JsonNode node, String field) {
		String value = text(node, field);
		if (value == null) {
			throw new IllegalArgumentException(field);
		}
		return value;
	}

	private static void copy(JsonNode raw, Map<String, Object> args, String field) {
		if (text(raw, field) != null) {
			args.put(field, text(raw, field));
		}
	}

}
