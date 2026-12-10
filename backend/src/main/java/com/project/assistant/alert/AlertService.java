package com.project.assistant.alert;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.project.assistant.schedule.TaskOwners;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;
import com.project.assistant.schedule.ScheduleStore;
import com.project.assistant.slack.SlackNotifier;

/** 알림 점검·목록·미루기. 목록은 부를 때마다 점검해 지금 상태를 돌려준다. */
@Service
public class AlertService {

	public static final List<String> STATUSES = List.of("ACTIVE", "SNOOZED", "DONE");

	private static final String SELECT = "SELECT id, kind, title, detail, priority, target_type, target_id, "
			+ "document_id, done, snoozed_until, slack_notified_at FROM alerts";

	/** 계약의 Alert */
	public record Alert(long id, String kind, String title, String detail, int priority, String status,
			OffsetDateTime snoozedUntil, Long documentId, String targetType, long targetId,
			OffsetDateTime slackNotifiedAt) {
	}

	private final JdbcTemplate jdbc;

	private final ScheduleStore schedule;

	private final SlackNotifier slack;

	private final TaskOwners owners;

	public AlertService(JdbcTemplate jdbc, ScheduleStore schedule, SlackNotifier slack, TaskOwners owners) {
		this.owners = owners;
		this.jdbc = jdbc;
		this.schedule = schedule;
		this.slack = slack;
	}

	/** 답장이 필요한데 확정한 초안이 없는 메일 */
	List<AlertRules.Mail> unansweredMails() {
		return jdbc.query("SELECT d.id, d.title, coalesce(d.received_at, d.created_at) AS received FROM documents d "
				+ "WHERE d.file_type = 'eml' AND d.status = 'READY' AND d.needs_reply AND NOT EXISTS ("
				+ "SELECT 1 FROM approval_items a WHERE a.type = 'draft' AND a.ref_id = d.id "
				+ "AND a.status IN ('APPROVED', 'EDITED')) ORDER BY d.id",
				(rs, i) -> new AlertRules.Mail(rs.getLong("id"), rs.getString("title"),
						rs.getObject("received", OffsetDateTime.class)));
	}

	/** @return 이번에 새로 ACTIVE가 된 알림 수 */
	public synchronized int scan() {
		List<AlertRules.Candidate> found = AlertRules.evaluate(schedule.registeredTasks(), schedule.allRegisteredEvents(),
				unansweredMails(), OffsetDateTime.now(Zones.KST));
		int created = 0;
		Set<String> keys = new HashSet<>();
		for (AlertRules.Candidate c : found) {
			keys.add(c.key());
			List<Boolean> done = jdbc.queryForList("SELECT done FROM alerts WHERE alert_key = ?", Boolean.class, c.key());
			if (done.isEmpty()) {
				jdbc.update("INSERT INTO alerts (alert_key, kind, title, detail, priority, target_type, target_id, "
						+ "document_id, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", c.key(), c.kind(), c.title(),
						c.detail(), c.priority(), c.targetType(), c.targetId(), c.documentId(), OffsetDateTime.now());
				created++;
				continue;
			}
			// 없어졌다가 다시 생긴 조건은 새 알림처럼 보인다(미룬 것도 푼다).
			if (done.get(0)) {
				jdbc.update("UPDATE alerts SET done = FALSE, snoozed_until = NULL WHERE alert_key = ?", c.key());
				created++;
			}
			jdbc.update("UPDATE alerts SET title = ?, detail = ?, priority = ?, target_id = ?, document_id = ? "
					+ "WHERE alert_key = ?", c.title(), c.detail(), c.priority(), c.targetId(), c.documentId(), c.key());
		}
		for (String key : jdbc.queryForList("SELECT alert_key FROM alerts WHERE NOT done", String.class)) {
			if (!keys.contains(key)) {
				jdbc.update("UPDATE alerts SET done = TRUE WHERE alert_key = ?", key);
			}
		}
		slack.notifyPendingAsync();
		return created;
	}

	public List<Alert> list(String status) {
		String wanted = status == null ? "ACTIVE" : status;
		if (!STATUSES.contains(wanted)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID",
					"status는 " + String.join(", ", STATUSES) + " 중 하나여야 합니다.");
		}
		scan();
		// 점검은 모두의 것을 하고, 보여 줄 때 남의 할 일 알림을 뺀다.
		var hidden = owners.hidden();
		var documents = owners.hiddenDocuments();
		var events = owners.hiddenEvents();
		// 겹침 알림에는 두 일정의 제목이 들어가서, 하나라도 못 보는 일정이면 뺀다.
		var conflicts = new HashSet<Long>();
		jdbc.query("SELECT id, alert_key FROM alerts WHERE alert_key LIKE 'EVENT_CONFLICT:%'", (rs) -> {
			String[] key = rs.getString("alert_key").split(":");
			if (events.contains(Long.parseLong(key[1])) || events.contains(Long.parseLong(key[2]))) {
				conflicts.add(rs.getLong("id"));
			}
		});
		return jdbc.query(SELECT + " ORDER BY priority DESC, id", this::alert)
			.stream()
			.filter(a -> a.status().equals(wanted))
			.filter(a -> !("task".equals(a.targetType()) && hidden.contains(a.targetId())))
			.filter(a -> !conflicts.contains(a.id()))
			// 일정 알림은 남기고 원문 링크만 뺀다.
			.map(a -> a.documentId() == null || !documents.contains(a.documentId()) ? a
					: new Alert(a.id(), a.kind(), a.title(), a.detail(), a.priority(), a.status(), a.snoozedUntil(),
							null, a.targetType(), a.targetId(), a.slackNotifiedAt()))
			.toList();
	}

	public Alert snooze(long id, OffsetDateTime until) {
		if (until == null || !until.isAfter(OffsetDateTime.now())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID", "until은 지금보다 뒤의 시각이어야 합니다.");
		}
		scan();
		Alert alert = find(id);
		if (alert.status().equals("DONE")) {
			throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "이미 끝난 알림입니다.");
		}
		jdbc.update("UPDATE alerts SET snoozed_until = ? WHERE id = ?", until, id);
		return find(id);
	}

	private Alert find(long id) {
		return jdbc.query(SELECT + " WHERE id = ?", this::alert, id)
			.stream()
			.findFirst()
			.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "알림을 찾을 수 없습니다."));
	}

	private Alert alert(ResultSet rs, int index) throws SQLException {
		OffsetDateTime until = Zones.kst(rs.getObject("snoozed_until", OffsetDateTime.class));
		boolean snoozed = until != null && until.isAfter(OffsetDateTime.now());
		String status = rs.getBoolean("done") ? "DONE" : snoozed ? "SNOOZED" : "ACTIVE";
		return new Alert(rs.getLong("id"), rs.getString("kind"), rs.getString("title"), rs.getString("detail"),
				rs.getInt("priority"), status, status.equals("SNOOZED") ? until : null,
				rs.getObject("document_id", Long.class), rs.getString("target_type"), rs.getLong("target_id"),
				Zones.kst(rs.getObject("slack_notified_at", OffsetDateTime.class)));
	}

}
