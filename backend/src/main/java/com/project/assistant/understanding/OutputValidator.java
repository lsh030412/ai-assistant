package com.project.assistant.understanding;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import com.project.assistant.common.Zones;
import com.project.assistant.document.Warning;
import com.project.assistant.receipt.ReceiptData;
import com.project.assistant.understanding.Understanding.AmountItem;
import com.project.assistant.understanding.Understanding.CompanyItem;
import com.project.assistant.understanding.Understanding.EventItem;
import com.project.assistant.understanding.Understanding.TaskItem;

import com.project.assistant.common.Sensitive;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * 모델 출력의 규칙 검증(F2-3)과 근거 확인(F2-2).
 * 형식 전체가 틀렸으면 {@link InvalidOutputException}, 항목 하나가 틀렸으면 그 항목만 버리고 warnings에 적는다.
 */
final class OutputValidator {

	static final Set<String> CATEGORIES = Set.of("견적/주문", "결제/정산", "일정/약속", "문의/요청", "서류/증빙", "공지/광고", "기타");

	private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

	private static final Pattern LOCAL_DATE_TIME = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2})?");

	private static final int MAX_TITLE = 200;

	/** 주민번호, 카드번호, 계좌번호 모양 (전화번호 010-… 은 두 번째 묶음이 4자리라 계좌 모양에서 뺀다) */

	/** 모델이 다른 분류도 그럴듯하다고 했을 때 확신도의 상한. 확인 필요 기준(0.7)보다 낮다. */
	static final float AMBIGUOUS_CONFIDENCE = 0.65f;

	private final JsonMapper json;

	OutputValidator(JsonMapper json) {
		this.json = json;
	}

	static final class InvalidOutputException extends Exception {

		InvalidOutputException(String message) {
			super(message);
		}

	}

	Understanding validate(String raw, EvidenceMatcher evidence, List<Warning> inherited) throws InvalidOutputException {
		JsonNode root;
		try {
			root = json.readTree(stripFence(raw));
		}
		catch (JacksonException ex) {
			throw new InvalidOutputException("JSON으로 읽을 수 없습니다.");
		}
		if (!root.isObject()) {
			throw new InvalidOutputException("JSON 객체가 아닙니다.");
		}
		List<Warning> warnings = new ArrayList<>(inherited);

		String category = text(root.path("category"));
		if (category == null || !CATEGORIES.contains(category)) {
			throw new InvalidOutputException("category가 7개 목록에 없습니다: " + category);
		}
		float confidence = 0f;
		JsonNode conf = root.path("confidence");
		if (conf.isNumber() && conf.asDouble() >= 0 && conf.asDouble() <= 1) {
			confidence = (float) conf.asDouble();
		}
		else {
			warnings.add(new Warning("confidence", "확신도가 0~1 숫자가 아니어서 0으로 처리했습니다."));
		}
		String alt = text(root.path("alt_category"));
		if (alt != null && CATEGORIES.contains(alt) && !alt.equals(category)) {
			if (confidence > AMBIGUOUS_CONFIDENCE) {
				confidence = AMBIGUOUS_CONFIDENCE;
			}
			warnings.add(new Warning("category", "분류가 애매합니다. '" + alt + "'일 수도 있어 확인이 필요합니다."));
		}
		String summary = text(root.path("summary"));
		if (summary == null || summary.isBlank()) {
			warnings.add(new Warning("summary", "요약이 비어 있습니다."));
			summary = null;
		}

		// AI에게 내리는 지시처럼 보이는 줄이 있으면 그 앞 내용만 근거로 인정한다.
		int instruction = InstructionDetector.firstInstructionLine(evidence.source());
		String trusted = instruction < 0 ? null : squash(evidence.source().substring(0, instruction));
		if (trusted != null) {
			warnings.add(new Warning("instruction",
					"AI에게 내리는 지시처럼 보이는 문구가 있습니다. 그 줄부터의 내용으로는 할 일·일정·거래처·금액을 만들지 않았습니다."));
		}
		Proof proof = text -> evidence.resolve(text)
			.filter(found -> trusted == null || trusted.contains(squash(found)));

		return new Understanding(category, confidence, summary, tasks(root.path("tasks"), proof, warnings),
				events(root.path("events"), proof, warnings), companies(root.path("companies"), proof, warnings),
				amounts(root.path("amounts"), proof, warnings), warnings, needsReply(root), replyDraft(root, warnings),
				receipt(root.path("receipt")));
	}

	/** 근거 문장을 확인해 저장할 문장을 돌려준다. 인정하지 않으면 비어 있다. */
	private interface Proof {

		Optional<String> resolve(String evidence);

	}

	private static String squash(String s) {
		return s.replaceAll("\\s+", "");
	}

	private static boolean needsReply(JsonNode root) {
		return root.path("needs_reply").isBoolean() && root.path("needs_reply").asBoolean();
	}

	/** 답장 초안. 답이 필요 없으면 버리고, 계좌·주민번호·카드번호 모양은 가린다. */
	private static String replyDraft(JsonNode root, List<Warning> warnings) {
		String draft = text(root.path("reply_draft"));
		if (!needsReply(root)) {
			return null;
		}
		if (draft == null || draft.isBlank()) {
			warnings.add(new Warning("draft", "답장이 필요해 보이지만 초안을 만들지 못했습니다."));
			return null;
		}
		String masked = Sensitive.mask(draft.strip());
		if (!masked.equals(draft.strip())) {
			warnings.add(new Warning("draft", "초안에서 번호 형태의 민감한 정보를 가렸습니다."));
		}
		return masked;
	}

	/** 영수증 필드. 틀려 보여도 읽은 값을 그대로 둔다(경고는 저장 후 검증에서 만든다). */
	private static ReceiptData receipt(JsonNode node) {
		if (!node.isObject()) {
			return null;
		}
		List<ReceiptData.Item> items = new ArrayList<>();
		for (JsonNode item : array(node.path("items"))) {
			String name = title(item.path("name"));
			if (name != null) {
				items.add(item(name, item));
			}
		}
		String dateText = text(node.path("date"));
		return new ReceiptData(title(node.path("vendor")), dateText == null ? null : date(dateText),
				amount(node.path("total")), items);
	}

	private List<TaskItem> tasks(JsonNode node, Proof evidence, List<Warning> warnings) {
		List<TaskItem> result = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (JsonNode item : array(node)) {
			String title = title(item.path("title"));
			if (title == null) {
				warnings.add(new Warning("tasks", "제목이 없는 할 일을 버렸습니다."));
				continue;
			}
			LocalDate due = null;
			String dueText = text(item.path("due"));
			if (dueText != null && !dueText.isBlank()) {
				due = date(dueText);
				if (due == null) {
					warnings.add(new Warning("tasks", "할 일 '" + title + "': 기한 형식이 올바르지 않아 버렸습니다(" + dueText + ")."));
					continue;
				}
			}
			Optional<String> proof = evidence.resolve(text(item.path("evidence")));
			if (proof.isEmpty()) {
				warnings.add(new Warning("tasks", "할 일 '" + title + "': 원문에서 인정할 근거를 찾지 못해 버렸습니다."));
				continue;
			}
			if (seen.add(title + "|" + due)) {
				result.add(new TaskItem(title, due, proof.get()));
			}
		}
		return result;
	}

	private List<EventItem> events(JsonNode node, Proof evidence, List<Warning> warnings) {
		List<EventItem> result = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (JsonNode item : array(node)) {
			String title = title(item.path("title"));
			if (title == null) {
				warnings.add(new Warning("events", "제목이 없는 일정을 버렸습니다."));
				continue;
			}
			String startText = text(item.path("start"));
			Moment start = moment(startText);
			if (start == null) {
				warnings.add(new Warning("events", "일정 '" + title + "': 시작 시각 형식이 올바르지 않아 버렸습니다(" + startText + ")."));
				continue;
			}
			// 모델이 15:00을 적고도 종일이라고 하는 일이 있다. 자정이 아닌 시각이 있으면 그 시각을 따른다.
			boolean allDay = start.dateOnly() || (start.value().toLocalTime().equals(java.time.LocalTime.MIDNIGHT)
					&& (item.path("all_day").asBoolean(false) || item.path("allDay").asBoolean(false)));
			OffsetDateTime startAt = allDay ? start.value().toLocalDate().atStartOfDay(Zones.KST).toOffsetDateTime()
					: start.value();
			OffsetDateTime endAt = null;
			String endText = text(item.path("end"));
			if (endText != null && !endText.isBlank()) {
				Moment end = moment(endText);
				if (end == null || end.value().isBefore(startAt)) {
					warnings.add(new Warning("events", "일정 '" + title + "': 끝 시각이 올바르지 않아 비웠습니다(" + endText + ")."));
				}
				else {
					endAt = allDay ? end.value().toLocalDate().atStartOfDay(Zones.KST).toOffsetDateTime()
							: end.value();
				}
			}
			Optional<String> proof = evidence.resolve(text(item.path("evidence")));
			if (proof.isEmpty()) {
				warnings.add(new Warning("events", "일정 '" + title + "': 원문에서 인정할 근거를 찾지 못해 버렸습니다."));
				continue;
			}
			if (seen.add(title + "|" + startAt)) {
				result.add(new EventItem(title, startAt, endAt, allDay, text(item.path("location")), proof.get()));
			}
		}
		return result;
	}

	private List<CompanyItem> companies(JsonNode node, Proof evidence, List<Warning> warnings) {
		List<CompanyItem> result = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (JsonNode item : array(node)) {
			String mention = text(item.path("mention"));
			String name = title(item.path("name"));
			if (name == null) {
				name = title(item.path("mention"));
			}
			if (name == null) {
				warnings.add(new Warning("entities", "이름이 없는 거래처를 버렸습니다."));
				continue;
			}
			Optional<String> proof = evidence.resolve(text(item.path("evidence")));
			if (proof.isEmpty()) {
				warnings.add(new Warning("entities", "거래처 '" + name + "': 원문에서 인정할 근거를 찾지 못해 버렸습니다."));
				continue;
			}
			if (seen.add(NameNormalizer.key(name))) {
				result.add(new CompanyItem(name, mention == null || mention.isBlank() ? name : mention.strip(), proof.get()));
			}
		}
		return result;
	}

	private List<AmountItem> amounts(JsonNode node, Proof evidence, List<Warning> warnings) {
		List<AmountItem> result = new ArrayList<>();
		Set<Long> seen = new HashSet<>();
		for (JsonNode item : array(node)) {
			Long value = amount(item.path("value"));
			if (value == null) {
				warnings.add(new Warning("entities", "금액이 0 이상의 정수가 아니어서 버렸습니다."));
				continue;
			}
			// 금액이 없는 대화에서 모델이 0원을 만들어 넣는다.
			if (value == 0) {
				continue;
			}
			Optional<String> proof = evidence.resolve(text(item.path("evidence")));
			if (proof.isEmpty()) {
				warnings.add(new Warning("entities", "금액 " + value + "원: 원문에서 인정할 근거를 찾지 못해 버렸습니다."));
				continue;
			}
			if (seen.add(value)) {
				result.add(new AmountItem(value, proof.get()));
			}
		}
		return result;
	}

	private record Moment(OffsetDateTime value, boolean dateOnly) {
	}

	/** YYYY-MM-DD(종일), YYYY-MM-DDTHH:mm(한국 시간), 오프셋이 붙은 ISO-8601을 받는다. */
	private static Moment moment(String text) {
		if (text == null) {
			return null;
		}
		String s = text.strip();
		try {
			if (DATE.matcher(s).matches()) {
				return new Moment(LocalDate.parse(s).atStartOfDay(Zones.KST).toOffsetDateTime(), true);
			}
			if (LOCAL_DATE_TIME.matcher(s).matches()) {
				return new Moment(LocalDateTime.parse(s).atZone(Zones.KST).toOffsetDateTime(), false);
			}
			return new Moment(OffsetDateTime.parse(s), false);
		}
		catch (DateTimeException ex) {
			return null;
		}
	}

	private static LocalDate date(String text) {
		String s = text.strip();
		if (!DATE.matcher(s).matches()) {
			return null;
		}
		try {
			return LocalDate.parse(s);
		}
		catch (DateTimeException ex) {
			return null;
		}
	}

	/** 줄 금액이 인쇄돼 있으면 단가는 금액÷수량이다. 모델이 금액을 단가 자리에 베끼는 일이 있어 서버가 계산한다. */
	private static ReceiptData.Item item(String name, JsonNode node) {
		Long quantity = amount(node.path("quantity"));
		Long price = price(node.path("price"));
		Long line = price(node.path("amount"));
		if (line != null && quantity == null && price == null) {
			quantity = 1L;
		}
		if (line != null && quantity != null && quantity > 0 && line % quantity == 0
				&& (price == null || price * quantity != line)) {
			price = line / quantity;
		}
		return new ReceiptData.Item(name, quantity, price);
	}

	/** 품목 단가. 할인 줄은 음수다. */
	private static Long price(JsonNode node) {
		if (node.isIntegralNumber() && node.canConvertToLong()) {
			return node.asLong();
		}
		if (node.isString() && node.asString().strip().startsWith("-")) {
			Long positive = amount(JsonNodeFactory.instance.stringNode(node.asString().strip().substring(1)));
			return positive == null ? null : -positive;
		}
		return amount(node);
	}

	private static Long amount(JsonNode node) {
		if (node.isIntegralNumber() && node.canConvertToLong() && node.asLong() >= 0) {
			return node.asLong();
		}
		if (node.isString() && node.asString().strip().matches("\\d{1,3}(,\\d{3})*|\\d+")) {
			try {
				return Long.parseLong(node.asString().strip().replace(",", ""));
			}
			catch (NumberFormatException ex) {
				return null;
			}
		}
		return null;
	}

	private static Iterable<JsonNode> array(JsonNode node) {
		return node.isArray() ? node : List.<JsonNode>of();
	}

	private static String text(JsonNode node) {
		return node.isString() ? node.asString() : null;
	}

	private static String title(JsonNode node) {
		String t = text(node);
		if (t == null || t.isBlank()) {
			return null;
		}
		t = t.strip();
		return t.length() > MAX_TITLE ? t.substring(0, MAX_TITLE) : t;
	}

	/** 모델이 ```json 으로 감싸 보내는 경우를 벗긴다. */
	private static String stripFence(String raw) {
		String s = raw.strip();
		if (s.startsWith("```")) {
			int nl = s.indexOf('\n');
			int end = s.lastIndexOf("```");
			if (nl > 0 && end > nl) {
				return s.substring(nl + 1, end).strip();
			}
		}
		return s;
	}

}
