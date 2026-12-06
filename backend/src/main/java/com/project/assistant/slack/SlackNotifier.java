package com.project.assistant.slack;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;
import com.project.assistant.llm.PiiMasker;

import jakarta.annotation.PreDestroy;

/**
 * 앱에서 Slack으로 나가는 유일한 경로. 알림 채널 하나에만 쓰고, 나간 글 전체를 slack_sent에 남긴다.
 * 번호·메일 주소는 가려서 보낸다. 알림 하나는 한 번만 보낸다(slack_notified_at).
 */
@Component
public class SlackNotifier {

	private static final Logger log = LoggerFactory.getLogger(SlackNotifier.class);

	/** 한 번 점검에서 보내는 알림 수 상한. 설정을 처음 켰을 때 쌓여 있던 알림이 한꺼번에 쏟아지지 않게 한다. */
	static final int MAX_PER_RUN = 10;

	/** 계약의 SlackSent */
	public record Sent(long id, String kind, String text, Long alertId, OffsetDateTime sentAt, boolean success) {
	}

	private final SlackGateway gateway;

	private final JdbcTemplate jdbc;

	private final String notifyChannel;

	private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "slack-notify");
		thread.setDaemon(true);
		return thread;
	});

	public SlackNotifier(SlackGateway gateway, JdbcTemplate jdbc,
			@Value("${app.slack.notify-channel}") String notifyChannel) {
		this.gateway = gateway;
		this.jdbc = jdbc;
		this.notifyChannel = notifyChannel.strip();
	}

	@PreDestroy
	void shutdown() {
		worker.shutdown();
	}

	public boolean channelConfigured() {
		return !notifyChannel.isEmpty();
	}

	public boolean enabled() {
		return Boolean.TRUE.equals(
				jdbc.queryForObject("SELECT notify_enabled FROM slack_settings WHERE id = 1", Boolean.class));
	}

	public void setEnabled(boolean enabled) {
		jdbc.update("UPDATE slack_settings SET notify_enabled = ? WHERE id = 1", enabled);
	}

	/** 새로 ACTIVE가 된(아직 보내지 않은) 알림을 뒤에서 보낸다. 꺼져 있거나 채널이 없으면 아무것도 하지 않는다. */
	public void notifyPendingAsync() {
		if (!channelConfigured() || !gateway.configured() || !enabled()) {
			return;
		}
		worker.execute(this::notifyPending);
	}

	synchronized void notifyPending() {
		try {
			List<PendingAlert> pending = jdbc.query(
					"SELECT id, kind, title, detail FROM alerts WHERE NOT done AND slack_notified_at IS NULL "
							+ "AND (snoozed_until IS NULL OR snoozed_until <= now()) ORDER BY priority DESC, id LIMIT ?",
					(rs, i) -> new PendingAlert(rs.getLong("id"), rs.getString("kind"), rs.getString("title"),
							rs.getString("detail")),
					MAX_PER_RUN);
			for (PendingAlert alert : pending) {
				// 한 번만 보낸다: 보내기 전에 표시해 두고, 실패해도 다시 보내지 않는다(기록에 실패로 남음).
				jdbc.update("UPDATE alerts SET slack_notified_at = now() WHERE id = ?", alert.id());
				send("ALERT", alertText(alert), alert.id());
			}
		}
		catch (RuntimeException ex) {
			log.warn("Slack 알림 보내기 실패: {}", ex.getMessage());
		}
	}

	private record PendingAlert(long id, String kind, String title, String detail) {
	}

	static String alertText(PendingAlert alert) {
		String label = switch (alert.kind()) {
			case "DEADLINE" -> "마감 임박";
			case "UNANSWERED" -> "미답장";
			case "EVENT_CONFLICT" -> "일정 겹침";
			default -> "알림";
		};
		return "[" + label + "] " + alert.title() + (alert.detail().isBlank() ? "" : "\n" + alert.detail());
	}

	/** 사용자가 누른 시험 전송 */
	public Sent sendTest() {
		return sendNow("TEST", "AI 비서 연결 시험", null);
	}

	/** 사용자가 누른 브리핑 보내기 */
	public Sent sendBriefing(String text) {
		return sendNow("BRIEFING", text, null);
	}

	private Sent sendNow(String kind, String text, Long alertId) {
		if (!gateway.configured()) {
			throw new ApiException(HttpStatus.CONFLICT, "SLACK_NOT_CONNECTED", "Slack이 연결되지 않았습니다.");
		}
		if (!channelConfigured()) {
			throw new ApiException(HttpStatus.CONFLICT, "SLACK_NO_NOTIFY_CHANNEL", "알림 채널이 설정되지 않았습니다.");
		}
		Sent sent = send(kind, text, alertId);
		if (!sent.success()) {
			throw new ApiException(HttpStatus.BAD_GATEWAY, "SLACK_SEND_FAILED", "Slack이 메시지를 받지 않았습니다.");
		}
		return sent;
	}

	private Sent send(String kind, String text, Long alertId) {
		String outgoing = escape(new PiiMasker().mask(text));
		OffsetDateTime now = OffsetDateTime.now();
		boolean success = true;
		String error = null;
		try {
			gateway.postMessage(notifyChannel, outgoing);
		}
		catch (SlackException ex) {
			success = false;
			error = ex.getMessage();
			log.warn("Slack 보내기 실패: {}", ex.getMessage());
		}
		long id = jdbc.queryForObject("INSERT INTO slack_sent (kind, text, alert_id, sent_at, success, error) "
				+ "VALUES (?, ?, ?, ?, ?, ?) RETURNING id", Long.class, kind, outgoing, alertId, now, success, error);
		return new Sent(id, kind, outgoing, alertId, Zones.kst(now), success);
	}

	/** Slack은 &, <, >를 특별하게 읽는다(멘션·링크). 글자 그대로 보이게 바꾼다. */
	static String escape(String text) {
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	public List<Sent> sent() {
		return jdbc.query("SELECT id, kind, text, alert_id, sent_at, success FROM slack_sent ORDER BY id DESC LIMIT 100",
				(rs, i) -> new Sent(rs.getLong("id"), rs.getString("kind"), rs.getString("text"),
						rs.getObject("alert_id", Long.class),
						Zones.kst(rs.getObject("sent_at", OffsetDateTime.class)), rs.getBoolean("success")));
	}

}
