package com.project.assistant.api;

import java.net.URI;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.project.assistant.calendar.CalendarAccount;
import com.project.assistant.calendar.CalendarSync;

/** 계약의 구글 캘린더 경로. */
@RestController
public class CalendarController {

	private final CalendarAccount account;

	private final CalendarSync sync;

	private final String frontendUrl;

	public CalendarController(CalendarAccount account, CalendarSync sync,
			@Value("${app.frontend-url}") String frontendUrl) {
		this.account = account;
		this.sync = sync;
		this.frontendUrl = frontendUrl.replaceAll("/+$", "");
	}

	@GetMapping("/api/calendar/google/status")
	public CalendarAccount.Status status() {
		return account.status();
	}

	@PostMapping("/api/calendar/google/connect")
	public Map<String, String> connect() {
		return Map.of("authUrl", account.connectUrl());
	}

	@GetMapping("/api/calendar/google/callback")
	public ResponseEntity<Void> callback(@RequestParam(required = false) String code,
			@RequestParam(required = false) String state, @RequestParam(required = false) String error) {
		String result = account.callback(code, state, error) ? "connected" : "failed";
		return ResponseEntity.status(HttpStatus.FOUND)
			.location(URI.create(frontendUrl + "/settings?calendar=" + result))
			.build();
	}

	@PostMapping("/api/calendar/google/sync")
	public CalendarSync.Result sync() {
		return sync.sync();
	}

}
