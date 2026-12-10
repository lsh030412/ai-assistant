package com.project.assistant.gmail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;
import com.project.assistant.document.Document;
import com.project.assistant.document.DocumentService;

import jakarta.annotation.PreDestroy;
import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/** Gmail 연결과 동기화, 답장 보내기. 라벨로 고른 메일만 가져온다. 보내기는 사람이 누른 답장 하나씩이고 메일함은 바꾸지 않는다. */
@Service
public class GmailService {

	private static final int MAX_MESSAGES = 20;

	private static final long STATE_TTL_MS = 10 * 60 * 1000;

	private static final Session MAIL_SESSION = Session.getInstance(new Properties());

	private static final Logger log = LoggerFactory.getLogger(GmailService.class);

	/** 계약의 IntegrationStatus */
	public record Status(boolean connected, String account, OffsetDateTime lastSyncAt, String message,
			boolean canSend) {
	}

	public record SyncResult(int fetched, int skippedDuplicates) {
	}

	private record Account(String refreshToken, String account, OffsetDateTime lastSyncAt, String error,
			boolean canSend) {
	}

	private final GmailGateway gateway;

	private final JdbcTemplate jdbc;

	private final DocumentService documents;

	private final String query;

	private final long pollMinutes;

	/** connect에서 만든 값. 한 번만 쓰고 10분 뒤 버린다. */
	private final Map<String, Long> states = new ConcurrentHashMap<>();

	private final SecureRandom random = new SecureRandom();

	private ScheduledExecutorService scheduler;

	public GmailService(GmailGateway gateway, JdbcTemplate jdbc, DocumentService documents,
			@Value("${app.gmail.query}") String query, @Value("${app.gmail.poll-minutes}") long pollMinutes) {
		this.gateway = gateway;
		this.jdbc = jdbc;
		this.documents = documents;
		this.query = query;
		this.pollMinutes = pollMinutes;
	}

	@EventListener(ApplicationReadyEvent.class)
	void startPolling() {
		if (pollMinutes <= 0) {
			return;
		}
		scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
			Thread thread = new Thread(runnable, "gmail-poll");
			thread.setDaemon(true);
			return thread;
		});
		scheduler.scheduleWithFixedDelay(this::poll, pollMinutes, pollMinutes, TimeUnit.MINUTES);
	}

	@PreDestroy
	void shutdown() {
		if (scheduler != null) {
			scheduler.shutdown();
		}
	}

	private void poll() {
		try {
			if (gateway.configured() && account() != null && account().refreshToken() != null) {
				sync();
			}
		}
		catch (RuntimeException ex) {
			log.warn("Gmail 주기 동기화 실패: {}", ex.getMessage());
		}
	}

	public Status status() {
		if (!gateway.configured()) {
			return new Status(false, null, null, "Gmail 설정(클라이언트 ID·시크릿)이 없습니다.", false);
		}
		Account account = account();
		if (account == null) {
			return new Status(false, null, null, null, false);
		}
		return new Status(account.refreshToken() != null, account.account(),
				account.lastSyncAt() == null ? null
						: account.lastSyncAt().atZoneSameInstant(Zones.KST).toOffsetDateTime(),
				account.error(), account.refreshToken() != null && account.canSend());
	}

	public boolean canSend() {
		return status().canSend();
	}

	/** 답장을 받을 주소. Gmail에서 가져온 메일의 보낸 사람이며, 모델이 만든 값은 쓰지 않는다. */
	public Optional<String> replyAddress(Document document) {
		if (!"gmail".equals(document.getSource())) {
			return Optional.empty();
		}
		try {
			Address[] from = original(document).getFrom();
			if (from == null || from.length != 1 || !(from[0] instanceof InternetAddress sender)) {
				return Optional.empty();
			}
			sender.validate();
			return Optional.of(sender.getAddress());
		}
		catch (MessagingException | ApiException ex) {
			return Optional.empty();
		}
	}

	/** 원본 메일의 보낸 사람에게 body를 답장으로 보낸다. 실패하면 503이다. */
	public void sendReply(Document document, String body) {
		String to = replyAddress(document).orElseThrow();
		try {
			MimeMessage original = original(document);
			MimeMessage reply = new MimeMessage(MAIL_SESSION);
			reply.setRecipient(Message.RecipientType.TO, new InternetAddress(to));
			String subject = original.getSubject() == null ? "" : original.getSubject().strip();
			reply.setSubject(subject.regionMatches(true, 0, "Re:", 0, 3) ? subject : "Re: " + subject, "UTF-8");
			String messageId = original.getHeader("Message-ID", null);
			if (messageId != null) {
				reply.setHeader("In-Reply-To", messageId);
				reply.setHeader("References", messageId);
			}
			reply.setText(body, "UTF-8");
			ByteArrayOutputStream raw = new ByteArrayOutputStream();
			reply.writeTo(raw);
			gateway.send(gateway.accessToken(account().refreshToken()), raw.toByteArray());
		}
		catch (GmailException ex) {
			log.warn("Gmail 보내기 실패: {}", ex.getMessage());
			throw sendFailed(ex.getMessage());
		}
		catch (MessagingException | IOException ex) {
			log.warn("답장 메일을 만들지 못함", ex);
			throw sendFailed("답장 메일을 만들지 못했습니다.");
		}
	}

	private MimeMessage original(Document document) throws MessagingException {
		return new MimeMessage(MAIL_SESSION, new ByteArrayInputStream(documents.original(document)));
	}

	public String connectUrl() {
		if (!gateway.configured()) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GMAIL_NOT_CONFIGURED",
					"Gmail 설정(클라이언트 ID·시크릿)이 없습니다.");
		}
		long now = System.currentTimeMillis();
		states.values().removeIf(expires -> expires < now);
		byte[] bytes = new byte[24];
		random.nextBytes(bytes);
		String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		states.put(state, now + STATE_TTL_MS);
		return gateway.authUrl(state);
	}

	/** @return 연결에 성공했는지 */
	public boolean callback(String code, String state, String error) {
		Long expires = state == null ? null : states.remove(state);
		if (expires == null || expires < System.currentTimeMillis() || error != null || code == null) {
			return false;
		}
		try {
			GmailGateway.Tokens tokens = gateway.exchange(code);
			String email = gateway.emailAddress(tokens.accessToken());
			jdbc.update("INSERT INTO gmail_account (id, refresh_token, account, last_sync_at, error, can_send) "
					+ "VALUES (1, ?, ?, NULL, NULL, ?) ON CONFLICT (id) DO UPDATE SET refresh_token = EXCLUDED.refresh_token, "
					+ "account = EXCLUDED.account, error = NULL, can_send = EXCLUDED.can_send", tokens.refreshToken(), email,
					tokens.canSend());
			return true;
		}
		catch (GmailException ex) {
			log.warn("Gmail 연결 실패: {}", ex.getMessage());
			return false;
		}
	}

	public synchronized SyncResult sync() {
		Account account = account();
		if (!gateway.configured() || account == null || account.refreshToken() == null) {
			throw notConnected("Gmail이 연결되지 않았습니다.");
		}
		try {
			String access = gateway.accessToken(account.refreshToken());
			int fetched = 0;
			int skipped = 0;
			List<String> ids = new ArrayList<>(gateway.messageIds(access, query, MAX_MESSAGES));
			// 오래된 것부터 접수해 처리 순서가 받은 순서와 같게 한다.
			Collections.reverse(ids);
			for (String id : ids) {
				if (documents.hasExternalId(id)) {
					skipped++;
					continue;
				}
				byte[] raw = gateway.rawMessage(access, id);
				if (raw.length == 0 || raw.length > DocumentService.MAX_UPLOAD_BYTES) {
					log.warn("크기 때문에 가져오지 않은 메일이 있습니다({}바이트).", raw.length);
					continue;
				}
				documents.acceptMail(id, raw);
				fetched++;
			}
			jdbc.update("UPDATE gmail_account SET last_sync_at = ?, error = NULL WHERE id = 1", OffsetDateTime.now());
			return new SyncResult(fetched, skipped);
		}
		catch (GmailException ex) {
			if (ex.rejected()) {
				jdbc.update("UPDATE gmail_account SET refresh_token = NULL, error = ? WHERE id = 1", ex.getMessage());
				throw notConnected(ex.getMessage());
			}
			jdbc.update("UPDATE gmail_account SET error = ? WHERE id = 1", ex.getMessage());
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GMAIL_UNAVAILABLE", ex.getMessage());
		}
	}

	private Account account() {
		return jdbc.query("SELECT refresh_token, account, last_sync_at, error, can_send FROM gmail_account WHERE id = 1",
				(rs, row) -> new Account(rs.getString("refresh_token"), rs.getString("account"),
						rs.getObject("last_sync_at", OffsetDateTime.class), rs.getString("error"),
						rs.getBoolean("can_send")))
			.stream()
			.findFirst()
			.orElse(null);
	}

	private static ApiException sendFailed(String message) {
		return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GMAIL_SEND_FAILED", message);
	}

	private static ApiException notConnected(String message) {
		return new ApiException(HttpStatus.CONFLICT, "GMAIL_NOT_CONNECTED", message);
	}

}
