package com.project.assistant.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.project.assistant.alert.BriefingService;
import com.project.assistant.slack.SlackNotifier;
import com.project.assistant.slack.SlackService;

/** 계약의 slack 태그. 보내기는 {@link SlackNotifier}만 한다. */
@RestController
public class SlackController {

	public record Settings(Boolean notifyEnabled, Boolean notifyChannelConfigured, Integer inputChannelCount) {
	}

	public record SentList(List<SlackNotifier.Sent> items, long total) {
	}

	private final SlackService slack;

	private final SlackNotifier notifier;

	private final BriefingService briefing;

	public SlackController(SlackService slack, SlackNotifier notifier, BriefingService briefing) {
		this.slack = slack;
		this.notifier = notifier;
		this.briefing = briefing;
	}

	@GetMapping("/api/slack/status")
	public SlackService.Status status() {
		return slack.status();
	}

	@PostMapping("/api/slack/sync")
	public ResponseEntity<SlackService.SyncResult> sync() {
		return ResponseEntity.status(HttpStatus.ACCEPTED).body(slack.sync());
	}

	@PostMapping("/api/slack/test")
	public SlackNotifier.Sent test() {
		return notifier.sendTest();
	}

	@PostMapping("/api/slack/briefing")
	public SlackNotifier.Sent sendBriefing() {
		BriefingService.Briefing today = briefing.today();
		return notifier.sendBriefing("[오늘 브리핑 " + today.date() + "]\n" + today.text());
	}

	@GetMapping("/api/slack/sent")
	public SentList sent() {
		List<SlackNotifier.Sent> items = notifier.sent();
		return new SentList(items, items.size());
	}

	@GetMapping("/api/settings/slack")
	public Settings settings() {
		return current();
	}

	@PutMapping("/api/settings/slack")
	public Settings update(@RequestBody Settings body) {
		if (body.notifyEnabled() == null) {
			throw new com.project.assistant.common.ApiException(HttpStatus.BAD_REQUEST, "INVALID",
					"notifyEnabled가 필요합니다.");
		}
		notifier.setEnabled(body.notifyEnabled());
		return current();
	}

	private Settings current() {
		return new Settings(notifier.enabled(), notifier.channelConfigured(), slack.inputChannelCount());
	}

}
