package com.project.assistant.agent;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;
import com.project.assistant.llm.LlmClient;
import com.project.assistant.llm.LlmException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 명령을 계획(단계 목록)으로 바꾼다. 아무것도 실행하지 않는다.
 * 모델에는 명령 문장과 오늘 날짜만 보낸다. 문서 내용은 주지 않으므로 문서 속 지시가 계획에 섞일 수 없다.
 */
@Component
public class Planner {

	static final int MAX_STEPS = 6;

	private static final String CANNOT = "이 요청은 처리할 수 없습니다. 할 수 있는 일: 저장된 자료에서 찾기, 답장이 필요한 메일 모으기, 할 일 만들기, 답장 초안 만들기, 일정 보기·추가·수정, 빈 시간 찾기.";

	private static final String SYSTEM = """
			너는 작은 공방의 업무 비서의 계획 담당이다. 사용자의 명령을 실행할 단계 목록으로 바꾼다. 실행은 하지 않는다.
			쓸 수 있는 도구는 아래 여덟 가지뿐이다.
			- searchMemory {"question": "..."} : 저장된 메일·대화·자료에서 답을 찾는다.
			- listUnansweredMails {} : 답장이 필요한데 아직 초안을 확정하지 않은 메일을 모은다.
			- createTask {"title": "...", "due": "YYYY-MM-DD"} : 할 일을 만든다. due는 없으면 생략한다.
			- createDraft {"fromStep": 1} 또는 {"documentId": 12} : 답장 초안을 만든다. fromStep은 앞의 searchMemory·listUnansweredMails 단계 번호다. 발송하지 않는다.
			- listEvents {"from": "YYYY-MM-DD", "to": "YYYY-MM-DD"} : 그 날짜들의 일정을 본다(to 날짜 포함).
			- createEvent {"title": "...", "start": "YYYY-MM-DDTHH:MM:00+09:00", "end": "...", "location": "..."} : 일정을 추가한다. end와 location은 명령에 있을 때만. 시각이 없으면 start에 날짜만 쓰고 "allDay": true.
			- updateEvent {"titleContains": "...", "date": "YYYY-MM-DD", "start": "...", "end": "...", "title": "...", "location": "..."} : 있는 일정을 고친다. titleContains는 제목의 일부, date는 지금 잡혀 있는 날짜(말한 경우만). 나머지는 바꿀 것만.
			- findFreeSlots {"minutes": 60, "from": "YYYY-MM-DD", "to": "YYYY-MM-DD"} : 빈 시간을 찾는다. from·to는 명령에 기간이 있을 때만.
			규칙:
			- 메일·자료를 보내기(발송·전송·전달), 삭제(일정 취소 포함), 결제, 사람 초대는 할 수 없다. 이런 요청이면 steps를 비우고 message에 이유를 쓴다.
			  할 일 만들기나 검색 같은 다른 단계로 바꿔 넣지 않는다.
			- 명령에 필요한 단계만 만든다. 최대 6단계. 명령에 없는 일을 더하지 않는다.
			- createTask는 사용자가 할 일을 만들라고 한 경우에만 쓴다. due는 명령에 날짜가 있을 때만 넣는다.
			- 일정을 잡거나 바꾸라고 한 경우에만 createEvent·updateEvent를 쓴다. 날짜를 알 수 없으면 steps를 비우고 message에 묻는다.
			- "다음 주 화요일"처럼 말한 날짜는 직접 계산하지 말고 [이번 주]·[다음 주] 날짜표에서 그 요일의 날짜를 고른다. 주는 월요일에 시작한다.
			- message와 인자는 한국어로 쓴다.
			아래 형식의 JSON만 출력한다.
			{"steps": [{"tool": "listUnansweredMails", "args": {}}, {"tool": "createDraft", "args": {"fromStep": 1}}], "message": null}
			""";

	record Draft(List<Plan.Step> steps, String message) {
	}

	private final LlmClient llm;

	private final JsonMapper json;

	public Planner(LlmClient llm, JsonMapper json) {
		this.llm = llm;
		this.json = json;
	}

	/** 요일 계산을 모델에 맡기면 틀리므로 이번 주·다음 주(월요일 시작) 날짜표를 함께 준다. */
	static String dates(LocalDate today) {
		LocalDate monday = today.with(DayOfWeek.MONDAY);
		return "오늘: " + day(today) + "\n[이번 주] " + week(monday) + "\n[다음 주] " + week(monday.plusWeeks(1)) + "\n";
	}

	private static String week(LocalDate monday) {
		return monday.datesUntil(monday.plusWeeks(1)).map(Planner::day).collect(Collectors.joining(", "));
	}

	private static String day(LocalDate date) {
		return date + "(" + date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN) + ")";
	}

	Draft plan(String command) {
		String user = dates(LocalDate.now(Zones.KST)) + "명령: " + command;
		JsonNode reply;
		try {
			reply = json.readTree(llm.complete("plan", SYSTEM, user));
		}
		catch (LlmException ex) {
			throw unavailable(ex.getMessage());
		}
		catch (JacksonException ex) {
			throw unavailable("언어 모델의 계획 형식이 올바르지 않습니다. 다시 시도해 주세요.");
		}
		if (!reply.path("steps").isArray()) {
			throw unavailable("언어 모델의 계획 형식이 올바르지 않습니다. 다시 시도해 주세요.");
		}
		String message = reply.path("message").isString() ? reply.path("message").asString().strip() : "";
		List<Plan.Step> steps = validate(reply.path("steps"));
		if (steps == null || steps.isEmpty()) {
			// whitelist 밖의 도구나 잘못된 인자가 하나라도 있으면 계획 전체를 버린다.
			return new Draft(List.of(), steps != null && !message.isEmpty() ? message : CANNOT);
		}
		return new Draft(steps, null);
	}

	/** 도구 이름과 인자를 확인해 필요한 값만 남긴다. 하나라도 어긋나면 null. */
	private static List<Plan.Step> validate(JsonNode raw) {
		if (raw.size() > MAX_STEPS) {
			return null;
		}
		List<Plan.Step> steps = new ArrayList<>();
		for (JsonNode node : raw) {
			String tool = node.path("tool").isString() ? node.path("tool").asString() : "";
			Map<String, Object> args = args(tool, node.path("args"), steps);
			if (args == null) {
				return null;
			}
			steps.add(new Plan.Step(steps.size() + 1, tool, args, "PENDING", null, null));
		}
		return steps;
	}

	private static Map<String, Object> args(String tool, JsonNode raw, List<Plan.Step> earlier) {
		Map<String, Object> args = new LinkedHashMap<>();
		switch (tool) {
			case "searchMemory" -> {
				String question = text(raw, "question", 500);
				if (question == null) {
					return null;
				}
				args.put("question", question);
			}
			case "listUnansweredMails" -> {
			}
			case "createTask" -> {
				String title = text(raw, "title", 200);
				if (title == null) {
					return null;
				}
				args.put("title", title);
				JsonNode due = raw.path("due");
				if (due.isString() && !due.asString().isBlank()) {
					try {
						args.put("due", LocalDate.parse(due.asString()).toString());
					}
					catch (DateTimeParseException ex) {
						return null;
					}
				}
			}
			case "createDraft" -> {
				JsonNode documentId = raw.path("documentId");
				JsonNode fromStep = raw.path("fromStep");
				if (documentId.isIntegralNumber() && documentId.asLong() > 0 && !fromStep.isIntegralNumber()) {
					args.put("documentId", documentId.asLong());
				}
				else if (fromStep.isIntegralNumber() && !documentId.isIntegralNumber() && earlier.stream()
					.anyMatch(step -> step.no() == fromStep.asInt()
							&& (step.tool().equals("searchMemory") || step.tool().equals("listUnansweredMails")))) {
					args.put("fromStep", fromStep.asInt());
				}
				else {
					return null;
				}
			}
			default -> {
				return ScheduleTools.arguments(tool, raw);
			}
		}
		return args;
	}

	private static String text(JsonNode node, String field, int max) {
		String value = node.path(field).isString() ? node.path(field).asString().strip() : "";
		return value.isEmpty() || value.length() > max ? null : value;
	}

	private static ApiException unavailable(String message) {
		return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "LLM_UNAVAILABLE", message);
	}

}
