package com.project.assistant.messenger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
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
import org.springframework.transaction.annotation.Transactional;

import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;
import com.project.assistant.document.DocumentService;

import jakarta.annotation.PreDestroy;

/**
 * 사내 메신저. 방의 멤버만 그 방을 보고 쓸 수 있다.
 * 대화가 잠시 멈추면 아직 정리하지 않은 메시지를 묶어 문서 하나로 접수하고, 이후는 다른 자료와 같이 분석한다.
 * 정리 결과는 모든 직원이 보므로 1:1 방은 자동으로 정리하지 않고, 멤버가 눌렀을 때만 한다.
 */
@Service
public class ChatService {

	private static final Logger log = LoggerFactory.getLogger(ChatService.class);

	/** 한 번에 정리하는 메시지 수 */
	private static final int BATCH = 50;

	private static final int PAGE = 200;

	public record Room(long id, String kind, String name, long unread) {
	}

	/** file이면 body는 파일 이름이고 내용은 /api/chat/messages/{id}/file에서 받는다. */
	public record Message(long id, long userId, String userName, String body, OffsetDateTime sentAt, Long documentId,
			boolean file) {
	}

	public record Attachment(String name, byte[] content) {
	}

	public record Analysis(long documentId, int messageCount) {
	}

	private record Line(long id, String name, String body, OffsetDateTime sentAt) {
	}

	private final Path fileDir;

	private final JdbcTemplate jdbc;

	private final DocumentService documents;

	private final long idleSeconds;

	private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(runnable -> {
		Thread thread = new Thread(runnable, "chat-analyzer");
		thread.setDaemon(true);
		return thread;
	});

	public ChatService(JdbcTemplate jdbc, DocumentService documents,
			@Value("${app.chat.analyze-idle-seconds}") long idleSeconds, @Value("${app.upload-dir}") String uploadDir) {
		this.fileDir = Path.of(uploadDir, "chat").toAbsolutePath();
		this.jdbc = jdbc;
		this.documents = documents;
		this.idleSeconds = idleSeconds;
	}

	@EventListener(ApplicationReadyEvent.class)
	void startTimer() {
		if (idleSeconds > 0) {
			long every = Math.min(30, idleSeconds);
			timer.scheduleWithFixedDelay(this::analyzeIdleRooms, every, every, TimeUnit.SECONDS);
		}
	}

	@PreDestroy
	void stopTimer() {
		timer.shutdown();
	}

	/** 내가 들어 있는 방. 1:1 방의 이름은 상대 이름이다. */
	public List<Room> rooms(long userId) {
		return jdbc.query("""
				SELECT r.id, r.kind,
				       COALESCE(r.name, (SELECT string_agg(u.name, ', ') FROM chat_members o JOIN users u ON u.id = o.user_id
				                         WHERE o.room_id = r.id AND o.user_id <> m.user_id)) AS title,
				       (SELECT count(*) FROM chat_messages x
				        WHERE x.room_id = r.id AND x.id > m.last_read_id AND x.user_id <> m.user_id) AS unread
				FROM chat_members m JOIN chat_rooms r ON r.id = m.room_id
				WHERE m.user_id = ?
				ORDER BY (SELECT max(id) FROM chat_messages x WHERE x.room_id = r.id) DESC NULLS LAST, r.id
				""", (rs, i) -> new Room(rs.getLong("id"), rs.getString("kind"), rs.getString("title"), rs.getLong("unread")),
				userId);
	}

	/** 상대가 한 명이고 이름이 없으면 1:1 방(이미 있으면 그 방), 아니면 단체방. */
	@Transactional
	public synchronized Room createRoom(long userId, String name, List<Long> memberIds) {
		Set<Long> others = new LinkedHashSet<>(memberIds == null ? List.of() : memberIds);
		others.remove(userId);
		others.remove(null);
		if (others.isEmpty()) {
			throw invalid("대화할 사람을 골라 주세요.");
		}
		for (Long other : others) {
			if (jdbc.queryForObject("SELECT count(*) FROM users WHERE id = ?", Long.class, other) == 0) {
				throw invalid("없는 사람이 있습니다.");
			}
		}
		String title = name == null ? "" : name.strip();
		if (title.length() > 50) {
			throw invalid("방 이름은 50자까지입니다.");
		}
		boolean direct = others.size() == 1 && title.isEmpty();
		if (direct) {
			List<Long> existing = jdbc.queryForList("""
					SELECT r.id FROM chat_rooms r
					WHERE r.kind = 'DIRECT'
					  AND EXISTS (SELECT 1 FROM chat_members WHERE room_id = r.id AND user_id = ?)
					  AND EXISTS (SELECT 1 FROM chat_members WHERE room_id = r.id AND user_id = ?)
					""", Long.class, userId, others.iterator().next());
			if (!existing.isEmpty()) {
				return room(userId, existing.get(0));
			}
		}
		else if (title.isEmpty()) {
			throw invalid("단체방은 이름을 적어 주세요.");
		}
		long roomId = jdbc.queryForObject("INSERT INTO chat_rooms (kind, name) VALUES (?, ?) RETURNING id", Long.class,
				direct ? "DIRECT" : "GROUP", direct ? null : title);
		others.add(userId);
		for (Long member : others) {
			jdbc.update("INSERT INTO chat_members (room_id, user_id) VALUES (?, ?)", roomId, member);
		}
		return room(userId, roomId);
	}

	/** after보다 뒤의 메시지(최대 200개, after가 0이면 마지막 200개). 읽은 위치를 옮긴다. */
	public List<Message> messages(long userId, long roomId, long after) {
		room(userId, roomId);
		List<Message> found = jdbc.query("""
				SELECT * FROM (
				  SELECT x.id, x.user_id, u.name, x.body, x.sent_at, x.document_id, x.file_path
				  FROM chat_messages x JOIN users u ON u.id = x.user_id
				  WHERE x.room_id = ? AND x.id > ? ORDER BY x.id DESC LIMIT ?) latest
				ORDER BY id
				""", (rs, i) -> new Message(rs.getLong("id"), rs.getLong("user_id"), rs.getString("name"),
				rs.getString("body"), Zones.kst(rs.getObject("sent_at", OffsetDateTime.class)),
				rs.getObject("document_id", Long.class), rs.getString("file_path") != null), roomId, after, PAGE);
		if (!found.isEmpty()) {
			jdbc.update("UPDATE chat_members SET last_read_id = GREATEST(last_read_id, ?) WHERE room_id = ? AND user_id = ?",
					found.get(found.size() - 1).id(), roomId, userId);
		}
		return found;
	}

	public Message send(long userId, long roomId, String body) {
		room(userId, roomId);
		String text = body == null ? "" : body.strip();
		if (text.isEmpty() || text.length() > 2000) {
			throw invalid("메시지는 1~2000자입니다.");
		}
		long id = jdbc.queryForObject("INSERT INTO chat_messages (room_id, user_id, body) VALUES (?, ?, ?) RETURNING id",
				Long.class, roomId, userId, text);
		return messages(userId, roomId, id - 1).get(0);
	}

	/** 사진·파일 올리기. 저장 이름은 서버가 정해서, 올린 이름이 경로에 쓰이지 않는다. */
	public Message sendFile(long userId, long roomId, String filename, byte[] content) {
		room(userId, roomId);
		if (content.length == 0) {
			throw invalid("빈 파일입니다.");
		}
		if (content.length > DocumentService.MAX_UPLOAD_BYTES) {
			throw DocumentService.fileTooLarge();
		}
		String name = filename == null ? "" : filename.replaceAll("^.*[\\\\/]", "").replaceAll("\\p{Cntrl}", "").strip();
		if (name.isEmpty()) {
			name = "파일";
		}
		if (name.length() > 200) {
			name = name.substring(name.length() - 200);
		}
		String stored = UUID.randomUUID().toString();
		try {
			Files.createDirectories(fileDir);
			Files.write(fileDir.resolve(stored), content);
		}
		catch (IOException ex) {
			throw new IllegalStateException("파일을 저장하지 못했습니다.", ex);
		}
		long id = jdbc.queryForObject(
				"INSERT INTO chat_messages (room_id, user_id, body, file_path) VALUES (?, ?, ?, ?) RETURNING id",
				Long.class, roomId, userId, name, stored);
		return messages(userId, roomId, id - 1).get(0);
	}

	/** 그 방의 멤버만 받을 수 있다. */
	public Attachment file(long userId, long messageId) {
		List<String[]> found = jdbc.query("""
				SELECT x.body, x.file_path FROM chat_messages x
				JOIN chat_members m ON m.room_id = x.room_id AND m.user_id = ?
				WHERE x.id = ? AND x.file_path IS NOT NULL
				""", (rs, i) -> new String[] { rs.getString("body"), rs.getString("file_path") }, userId, messageId);
		if (found.isEmpty()) {
			throw notFound();
		}
		try {
			return new Attachment(found.get(0)[0], Files.readAllBytes(fileDir.resolve(found.get(0)[1])));
		}
		catch (IOException ex) {
			log.warn("채팅 파일이 없습니다: 메시지 {}", messageId, ex);
			throw notFound();
		}
	}

	/** 지금 정리하기. */
	public Analysis analyze(long userId, long roomId) {
		room(userId, roomId);
		Analysis analysis = analyzeRoom(roomId);
		if (analysis == null) {
			throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "새로 정리할 대화가 없습니다.");
		}
		return analysis;
	}

	/** 마지막 메시지 뒤로 idleSeconds가 지난 전체방·단체방을 정리한다. */
	void analyzeIdleRooms() {
		try {
			List<Long> idle = jdbc.queryForList("""
					SELECT x.room_id FROM chat_messages x JOIN chat_rooms r ON r.id = x.room_id
					WHERE x.document_id IS NULL AND r.kind <> 'DIRECT'
					GROUP BY x.room_id HAVING max(x.sent_at) <= now() - make_interval(secs => ?)
					""", Long.class, (double) idleSeconds);
			idle.forEach(this::analyzeRoom);
		}
		catch (RuntimeException ex) {
			// 예외가 밖으로 나가면 타이머가 멈춘다.
			log.warn("메신저 대화 자동 정리에 실패했습니다.", ex);
		}
	}

	/** 아직 정리하지 않은 메시지를 문서로 접수한다. 없으면 null. */
	private synchronized Analysis analyzeRoom(long roomId) {
		List<Line> lines = jdbc.query("""
				SELECT x.id, u.name, CASE WHEN x.file_path IS NULL THEN x.body ELSE '(파일: ' || x.body || ')' END AS body,
				       x.sent_at
				FROM chat_messages x JOIN users u ON u.id = x.user_id
				WHERE x.room_id = ? AND x.document_id IS NULL ORDER BY x.id LIMIT ?
				""", (rs, i) -> new Line(rs.getLong("id"), rs.getString("name"), rs.getString("body"),
				rs.getObject("sent_at", OffsetDateTime.class)), roomId, BATCH);
		if (lines.isEmpty()) {
			return null;
		}
		String name = jdbc.queryForObject("""
				SELECT COALESCE(r.name, (SELECT string_agg(u.name, ', ') FROM chat_members m JOIN users u ON u.id = m.user_id
				                         WHERE m.room_id = r.id))
				FROM chat_rooms r WHERE r.id = ?
				""", String.class, roomId);
		long first = lines.get(0).id();
		long last = lines.get(lines.size() - 1).id();
		long documentId = documents
			.acceptChat("chat:" + roomId + ":" + first, transcript(name, lines).getBytes(StandardCharsets.UTF_8))
			.getId();
		jdbc.update("UPDATE chat_messages SET document_id = ? WHERE room_id = ? AND id BETWEEN ? AND ? AND document_id IS NULL",
				documentId, roomId, first, last);
		return new Analysis(documentId, lines.size());
	}

	/** 카카오톡 내보내기와 같은 줄 모양으로 옮긴다. 날짜 줄이 있어야 "내일" 같은 말을 계산할 수 있다. */
	private static String transcript(String room, List<Line> lines) {
		List<String> out = new ArrayList<>();
		out.add("채팅방: " + room);
		LocalDate day = null;
		for (Line line : lines) {
			ZonedDateTime at = line.sentAt().atZoneSameInstant(Zones.KST);
			if (!at.toLocalDate().equals(day)) {
				day = at.toLocalDate();
				out.add("--------------- %d년 %d월 %d일 %s ---------------".formatted(day.getYear(), day.getMonthValue(),
						day.getDayOfMonth(), day.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.KOREAN)));
			}
			int hour = at.getHour() % 12 == 0 ? 12 : at.getHour() % 12;
			out.add("[%s] [%s %d:%02d] %s".formatted(line.name(), at.getHour() < 12 ? "오전" : "오후", hour, at.getMinute(),
					line.body()));
		}
		return String.join("\n", out);
	}

	/** 내가 멤버가 아닌 방은 있는지도 알려 주지 않는다. */
	private Room room(long userId, long roomId) {
		return rooms(userId).stream()
			.filter(r -> r.id() == roomId)
			.findFirst()
			.orElseThrow(ChatService::notFound);
	}

	private static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "요청한 항목을 찾을 수 없습니다.");
	}

	private static ApiException invalid(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "INVALID", message);
	}

}
