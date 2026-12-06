package com.project.assistant.slack;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;
import com.project.assistant.document.DocumentService;

/** Slack 입력 채널의 메시지를 문서로 가져온다. 읽기만 하고 Slack에는 아무것도 쓰지 않는다. */
@Service
public class SlackService {

	private static final Logger log = LoggerFactory.getLogger(SlackService.class);

	private static final int MAX_MESSAGES = 20;

	private static final Pattern LINK = Pattern.compile("<(https?://[^|>]+)\\|([^>]+)>");

	private static final Pattern URL = Pattern.compile("<(https?://[^>]+)>");

	/** 계약의 IntegrationStatus */
	public record Status(boolean connected, String account, OffsetDateTime lastSyncAt, String message) {
	}

	public record SyncResult(int fetched, int skippedDuplicates) {
	}

	private final SlackGateway gateway;

	private final JdbcTemplate jdbc;

	private final DocumentService documents;

	private final Set<String> inputChannels;

	private volatile SlackSocket socket;

	public SlackService(SlackGateway gateway, JdbcTemplate jdbc, DocumentService documents,
			@Value("${app.slack.input-channels}") String inputChannels) {
		this.gateway = gateway;
		this.jdbc = jdbc;
		this.documents = documents;
		this.inputChannels = Set.copyOf(java.util.Arrays.stream(inputChannels.split(","))
			.map(String::strip)
			.filter(s -> !s.isEmpty())
			.toList());
	}

	void attach(SlackSocket socket) {
		this.socket = socket;
	}

	public int inputChannelCount() {
		return inputChannels.size();
	}

	public boolean isInputChannel(String channel) {
		return inputChannels.contains(channel);
	}

	public Status status() {
		if (!gateway.configured()) {
			return new Status(false, null, null, "Slack 봇 토큰이 설정되지 않았습니다.");
		}
		if (inputChannels.isEmpty()) {
			return new Status(false, null, lastSync(), "입력 채널(SLACK_INPUT_CHANNELS)이 설정되지 않았습니다.");
		}
		String account;
		try {
			account = gateway.workspace();
		}
		catch (SlackException ex) {
			return new Status(false, null, lastSync(), ex.getMessage());
		}
		SlackSocket current = socket;
		boolean live = current != null && current.connected();
		String message = live ? null
				: gateway.socketConfigured() ? "실시간 연결을 기다리는 중입니다. 수동 가져오기는 쓸 수 있습니다."
						: "Slack 앱 토큰이 없어 실시간 수신은 꺼져 있습니다. 수동 가져오기는 쓸 수 있습니다.";
		return new Status(live, account, lastSync(), message);
	}

	/** 입력 채널마다 최근 메시지를 확인한다. 오래된 것부터 접수해 처리 순서가 받은 순서와 같게 한다. */
	public synchronized SyncResult sync() {
		if (!gateway.configured()) {
			throw new ApiException(HttpStatus.CONFLICT, "SLACK_NOT_CONNECTED", "Slack이 연결되지 않았습니다.");
		}
		int fetched = 0;
		int skipped = 0;
		try {
			for (String channel : inputChannels) {
				List<SlackGateway.Message> messages = new ArrayList<>(gateway.history(channel, MAX_MESSAGES));
				Collections.reverse(messages);
				for (SlackGateway.Message message : messages) {
					if (!isImportable(message)) {
						continue;
					}
					if (documents.hasExternalId(externalId(message))) {
						skipped++;
						continue;
					}
					List<SlackGateway.Message> replies = message.threadTs() == null ? List.of()
							: gateway.replies(channel, message.ts());
					accept(message, replies);
					fetched++;
				}
			}
			touch(null);
			return new SyncResult(fetched, skipped);
		}
		catch (SlackException ex) {
			touch(ex.getMessage());
			if (ex.rejected()) {
				throw new ApiException(HttpStatus.CONFLICT, "SLACK_NOT_CONNECTED", ex.getMessage());
			}
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SLACK_UNAVAILABLE", ex.getMessage());
		}
	}

	/** 실시간으로 받은 새 메시지 하나. 입력 채널의 사람이 쓴 최상위 메시지만 가져온다. */
	public void receive(SlackGateway.Message message) {
		if (!isInputChannel(message.channel()) || !isImportable(message)) {
			return;
		}
		// 실시간 수신은 이어지는 답글을 아직 모른다(수동 가져오기가 답글을 함께 담는다).
		if (message.threadTs() != null && !message.threadTs().equals(message.ts())) {
			return;
		}
		synchronized (this) {
			if (documents.hasExternalId(externalId(message))) {
				return;
			}
			accept(message, List.of());
			touch(null);
		}
	}

	private boolean isImportable(SlackGateway.Message message) {
		if (message.bot() || message.text() == null || message.text().isBlank() || message.ts().isBlank()) {
			return false;
		}
		// 답글은 최상위 메시지와 함께 담는다
		return message.threadTs() == null || message.threadTs().equals(message.ts());
	}

	private void accept(SlackGateway.Message message, List<SlackGateway.Message> replies) {
		StringBuilder text = new StringBuilder();
		text.append("채널: ").append(message.channel()).append('\n');
		text.append("보낸 사람: ").append(gateway.userName(message.user())).append('\n');
		text.append("시각: ").append(sentAt(message.ts())).append("\n\n");
		text.append(clean(message.text()));
		for (SlackGateway.Message reply : replies) {
			if (reply.bot() || reply.text() == null || reply.text().isBlank()) {
				continue;
			}
			text.append("\n\n[답글] ").append(gateway.userName(reply.user())).append(": ").append(clean(reply.text()));
		}
		byte[] bytes = text.toString().getBytes(StandardCharsets.UTF_8);
		if (bytes.length > DocumentService.MAX_UPLOAD_BYTES) {
			log.warn("크기 때문에 가져오지 않은 Slack 메시지가 있습니다.");
			return;
		}
		documents.acceptSlack(externalId(message), bytes);
	}

	static String externalId(SlackGateway.Message message) {
		return "slack:" + message.channel() + ":" + message.ts();
	}

	static OffsetDateTime sentAt(String ts) {
		try {
			long seconds = Long.parseLong(ts.substring(0, ts.indexOf('.') < 0 ? ts.length() : ts.indexOf('.')));
			return Instant.ofEpochSecond(seconds).atZone(Zones.KST).toOffsetDateTime();
		}
		catch (NumberFormatException ex) {
			return OffsetDateTime.now(Zones.KST);
		}
	}

	/** Slack 표기를 글자로: <url|이름> → 이름 (url), <url> → url, &amp; 등 되돌림 */
	static String clean(String text) {
		String result = LINK.matcher(text).replaceAll("$2 ($1)");
		result = URL.matcher(result).replaceAll("$1");
		return result.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
	}

	void touch(String error) {
		if (error == null) {
			jdbc.update("UPDATE slack_state SET last_sync_at = now(), error = NULL WHERE id = 1");
		}
		else {
			jdbc.update("UPDATE slack_state SET error = ? WHERE id = 1", error);
		}
	}

	private OffsetDateTime lastSync() {
		return Zones.kst(jdbc.queryForObject("SELECT last_sync_at FROM slack_state WHERE id = 1", OffsetDateTime.class));
	}

}
