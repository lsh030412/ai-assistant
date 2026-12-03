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

import com.project.assistant.gmail.GmailService;

/** 계약의 Gmail 경로. */
@RestController
public class GmailController {

	private final GmailService gmail;

	private final String frontendUrl;

	public GmailController(GmailService gmail, @Value("${app.frontend-url}") String frontendUrl) {
		this.gmail = gmail;
		this.frontendUrl = frontendUrl.replaceAll("/+$", "");
	}

	@GetMapping("/api/gmail/status")
	public GmailService.Status status() {
		return gmail.status();
	}

	@GetMapping("/api/gmail/connect")
	public Map<String, String> connect() {
		return Map.of("authUrl", gmail.connectUrl());
	}

	/** 구글 동의 화면이 돌려보내는 주소. 결과만 화면에 알린다. */
	@GetMapping("/api/gmail/callback")
	public ResponseEntity<Void> callback(@RequestParam(required = false) String code,
			@RequestParam(required = false) String state, @RequestParam(required = false) String error) {
		String result = gmail.callback(code, state, error) ? "connected" : "failed";
		return ResponseEntity.status(HttpStatus.FOUND)
			.location(URI.create(frontendUrl + "/settings?gmail=" + result))
			.build();
	}

	@PostMapping("/api/gmail/sync")
	public ResponseEntity<GmailService.SyncResult> sync() {
		return ResponseEntity.status(HttpStatus.ACCEPTED).body(gmail.sync());
	}

}
