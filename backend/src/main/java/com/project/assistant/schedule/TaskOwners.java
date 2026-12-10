package com.project.assistant.schedule;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.project.assistant.auth.CurrentUser;
import com.project.assistant.common.ApiException;

/**
 * 누구에게 무엇이 보이는지. 담당자가 있는 할 일은 그 사람에게만 보이고, 없으면 모두에게 보인다.
 * 일정은 공유한 것은 모두에게, 아니면 만든 사람이나 그 일정이 나온 대화방의 사람에게 보인다.
 * 담당자는 직접 만든 것은 만든 사람, 올린 파일에서 나온 것은 올린 사람이다.
 * 메신저 대화에서 나온 것은 근거 문장에 이름이 불린 직원, 없으면 그 말을 한 사람이다.
 */
@Component
public class TaskOwners {

	/** 메신저 문서의 한 줄: [이름] [오전 9:12] 내용 */
	private static final Pattern LINE = Pattern.compile("^\\[(.+?)\\] \\[(?:오전|오후) \\d{1,2}:\\d{2}\\] (.*)$");

	private record Person(long id, String name) {

		/** "김민수"는 "민수"로도 부른다. */
		boolean calledIn(String text) {
			return text.contains(name) || name.length() == 3 && text.contains(name.substring(1) + "님");
		}

	}

	private final JdbcTemplate jdbc;

	public TaskOwners(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** 지금 사용자에게 보이면 안 되는 할 일: 남이 맡은 것과, 내가 없는 대화방에서 나온 것. */
	public Set<Long> hidden() {
		Long me = CurrentUser.id();
		if (me == null) {
			return Set.of();
		}
		Set<Long> result = new HashSet<>(
				jdbc.queryForList("SELECT id FROM tasks WHERE owner_id <> ?", Long.class, me));
		Set<Long> documents = hiddenDocuments();
		jdbc.query("SELECT id, source_document_id FROM tasks WHERE source_document_id IS NOT NULL", (rs) -> {
			if (documents.contains(rs.getLong("source_document_id"))) {
				result.add(rs.getLong("id"));
			}
		});
		return result;
	}

	/** 메신저 대화를 정리한 문서는 그 대화방의 사람만 본다. 지금 사용자에게 보이면 안 되는 것. */
	public Set<Long> hiddenDocuments() {
		Long me = CurrentUser.id();
		if (me == null) {
			return Set.of();
		}
		return new HashSet<>(jdbc.queryForList("SELECT d.id FROM documents d WHERE d.file_type = 'chat_msg' "
				+ "AND NOT EXISTS (SELECT 1 FROM chat_messages x JOIN chat_members m ON m.room_id = x.room_id "
				+ "AND m.user_id = ? WHERE x.document_id = d.id)", Long.class, me));
	}

	/** 지금 사용자에게 보이면 안 되는 일정. */
	public Set<Long> hiddenEvents() {
		Long me = CurrentUser.id();
		if (me == null) {
			return Set.of();
		}
		return new HashSet<>(jdbc.queryForList("SELECT e.id FROM events e WHERE NOT e.shared "
				+ "AND e.owner_id IS DISTINCT FROM ? AND NOT (e.owner_id IS NULL AND EXISTS (SELECT 1 FROM chat_messages x "
				+ "JOIN chat_members m ON m.room_id = x.room_id AND m.user_id = ? "
				+ "WHERE x.document_id = e.source_document_id))", Long.class, me, me));
	}

	/** 지금 사용자가 만든 일정. 공유하지 않으면 본인만 본다. */
	public void claimEvent(long eventId, boolean shared) {
		if (CurrentUser.id() != null) {
			jdbc.update("UPDATE events SET owner_id = ?, shared = ? WHERE id = ?", CurrentUser.id(), shared, eventId);
		}
	}

	/** 공유를 켜고 끈다. 다른 사람이 만든 일정의 공유 설정은 바꾸지 못한다. */
	public void share(long eventId, boolean shared) {
		Long me = CurrentUser.id();
		if (me == null || jdbc.queryForObject("SELECT shared FROM events WHERE id = ?", Boolean.class, eventId) == shared) {
			return;
		}
		Long owner = jdbc.queryForObject("SELECT owner_id FROM events WHERE id = ?", Long.class, eventId);
		if (owner != null && !owner.equals(me)) {
			throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "일정을 만든 사람만 공유 설정을 바꿀 수 있습니다.");
		}
		// 공유를 끄면 1:1·단체방에서 나온 것은 그 방 사람에게, 나머지는 끈 사람에게만 남는다.
		jdbc.update("UPDATE events e SET shared = ?, owner_id = CASE WHEN ? OR e.owner_id IS NOT NULL THEN e.owner_id "
				+ "WHEN EXISTS (SELECT 1 FROM chat_messages x JOIN chat_rooms r ON r.id = x.room_id "
				+ "WHERE x.document_id = e.source_document_id AND r.kind <> 'ALL') THEN NULL ELSE ? END WHERE e.id = ?",
				shared, shared, me, eventId);
	}

	/** 지금 사용자가 만든 할 일. */
	public void claim(long taskId) {
		if (CurrentUser.id() != null) {
			jdbc.update("UPDATE tasks SET owner_id = ? WHERE id = ?", CurrentUser.id(), taskId);
		}
	}

	/** 지금 사용자가 올린 문서. */
	public void uploaded(long documentId) {
		if (CurrentUser.id() != null) {
			jdbc.update("UPDATE documents SET owner_id = ? WHERE id = ?", CurrentUser.id(), documentId);
		}
	}

	/** 문서에서 AI가 방금 뽑은 할 일의 담당자를 정한다. */
	public void assign(long documentId, boolean chat, String text) {
		jdbc.update("UPDATE tasks t SET owner_id = d.owner_id FROM documents d "
				+ "WHERE d.id = ? AND t.source_document_id = d.id AND t.origin = 'ai'", documentId);
		if (chat) {
			// 전체방에서 나온 일정만 모두에게 공유한다.
			jdbc.update("UPDATE events e SET shared = EXISTS (SELECT 1 FROM chat_messages x "
					+ "JOIN chat_rooms r ON r.id = x.room_id WHERE x.document_id = e.source_document_id "
					+ "AND r.kind = 'ALL') WHERE e.source_document_id = ? AND e.origin = 'ai'", documentId);
		}
		else {
			jdbc.update("UPDATE events e SET owner_id = d.owner_id, shared = d.owner_id IS NULL FROM documents d "
					+ "WHERE d.id = ? AND e.source_document_id = d.id AND e.origin = 'ai'", documentId);
		}
		if (!chat || text == null) {
			return;
		}
		List<Person> people = jdbc.query("SELECT id, name FROM users u WHERE EXISTS (SELECT 1 FROM chat_messages x "
				+ "JOIN chat_members m ON m.room_id = x.room_id AND m.user_id = u.id WHERE x.document_id = ?) ORDER BY id",
				(rs, i) -> new Person(rs.getLong("id"), rs.getString("name")), documentId);
		jdbc.query("SELECT id, evidence FROM tasks WHERE source_document_id = ? AND origin = 'ai'", (rs) -> {
			Long owner = owner(people, text, rs.getString("evidence"));
			if (owner != null) {
				jdbc.update("UPDATE tasks SET owner_id = ? WHERE id = ?", owner, rs.getLong("id"));
			}
		}, documentId);
	}

	private static Long owner(List<Person> people, String text, String evidence) {
		if (evidence == null) {
			return null;
		}
		// 모델이 근거에 [이름] [시각]을 함께 옮기기도 해서 본문만 남긴다.
		Matcher quoted = LINE.matcher(evidence.strip());
		String said = quoted.matches() ? quoted.group(2) : evidence.strip();
		String speaker = null;
		for (String line : text.split("\n")) {
			Matcher m = LINE.matcher(line);
			if (m.matches() && m.group(2).contains(said)) {
				speaker = m.group(1);
				break;
			}
		}
		for (Person person : people) {
			if (!person.name().equals(speaker) && person.calledIn(said)) {
				return person.id();
			}
		}
		for (Person person : people) {
			if (person.name().equals(speaker)) {
				return person.id();
			}
		}
		return null;
	}

}
