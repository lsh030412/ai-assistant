package com.project.assistant.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.project.assistant.auth.Sessions;
import com.project.assistant.auth.UserService;
import com.project.assistant.messenger.ChatService;

import jakarta.servlet.http.HttpServletRequest;

/** 계약의 사내 메신저. 모두 로그인이 필요하다. */
@RestController
public class ChatController {

	public record UserList(List<UserService.User> items) {
	}

	public record RoomList(List<ChatService.Room> items) {
	}

	public record MessageList(List<ChatService.Message> items) {
	}

	public record NewRoom(String name, List<Long> memberIds) {
	}

	public record NewMessage(String body) {
	}

	private final ChatService chat;

	private final UserService users;

	private final Sessions sessions;

	public ChatController(ChatService chat, UserService users, Sessions sessions) {
		this.chat = chat;
		this.users = users;
		this.sessions = sessions;
	}

	@GetMapping("/api/chat/users")
	public UserList users(HttpServletRequest request) {
		sessions.require(request);
		return new UserList(users.list());
	}

	@GetMapping("/api/chat/rooms")
	public RoomList rooms(HttpServletRequest request) {
		return new RoomList(chat.rooms(sessions.require(request).id()));
	}

	@PostMapping("/api/chat/rooms")
	@ResponseStatus(HttpStatus.CREATED)
	public ChatService.Room create(@RequestBody NewRoom body, HttpServletRequest request) {
		return chat.createRoom(sessions.require(request).id(), body.name(), body.memberIds());
	}

	@GetMapping("/api/chat/rooms/{id}/messages")
	public MessageList messages(@PathVariable long id, @RequestParam(defaultValue = "0") long after,
			HttpServletRequest request) {
		return new MessageList(chat.messages(sessions.require(request).id(), id, after));
	}

	@PostMapping("/api/chat/rooms/{id}/messages")
	@ResponseStatus(HttpStatus.CREATED)
	public ChatService.Message send(@PathVariable long id, @RequestBody NewMessage body, HttpServletRequest request) {
		return chat.send(sessions.require(request).id(), id, body.body());
	}

	@PostMapping("/api/chat/rooms/{id}/files")
	@ResponseStatus(HttpStatus.CREATED)
	public ChatService.Message upload(@PathVariable long id, @RequestPart("file") MultipartFile file,
			HttpServletRequest request) throws IOException {
		return chat.sendFile(sessions.require(request).id(), id, file.getOriginalFilename(), file.getBytes());
	}

	/** 사진은 화면에 바로 보여 주고, 나머지는 내려받게 한다(HTML 같은 것이 브라우저에서 실행되지 않게). */
	@GetMapping("/api/chat/messages/{id}/file")
	public ResponseEntity<byte[]> file(@PathVariable long id, HttpServletRequest request) {
		ChatService.Attachment attachment = chat.file(sessions.require(request).id(), id);
		MediaType image = imageType(attachment.content());
		ContentDisposition disposition = (image == null ? ContentDisposition.attachment() : ContentDisposition.inline())
			.filename(attachment.name(), StandardCharsets.UTF_8)
			.build();
		return ResponseEntity.ok()
			.contentType(image == null ? MediaType.APPLICATION_OCTET_STREAM : image)
			.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
			.header("X-Content-Type-Options", "nosniff")
			.body(attachment.content());
	}

	/** 파일 이름이 아니라 내용의 앞부분으로 판정한다. */
	private static MediaType imageType(byte[] b) {
		if (b.length > 4 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
			return MediaType.IMAGE_PNG;
		}
		if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
			return MediaType.IMAGE_JPEG;
		}
		if (b.length > 4 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') {
			return MediaType.IMAGE_GIF;
		}
		return null;
	}

	@PostMapping("/api/chat/rooms/{id}/analyze")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public ChatService.Analysis analyze(@PathVariable long id, HttpServletRequest request) {
		return chat.analyze(sessions.require(request).id(), id);
	}

}
