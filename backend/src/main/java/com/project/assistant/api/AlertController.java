package com.project.assistant.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.project.assistant.alert.AlertScanner;
import com.project.assistant.alert.AlertService;
import com.project.assistant.alert.BriefingService;

/** 계약의 alerts 태그. 알림은 앱 화면에만 보인다(밖으로 보내지 않음). */
@RestController
public class AlertController {

	public record AlertList(List<AlertService.Alert> items, long total) {
	}

	public record Snooze(OffsetDateTime until) {
	}

	private final AlertService alerts;

	private final AlertScanner scanner;

	private final BriefingService briefing;

	public AlertController(AlertService alerts, AlertScanner scanner, BriefingService briefing) {
		this.alerts = alerts;
		this.scanner = scanner;
		this.briefing = briefing;
	}

	@GetMapping("/api/alerts")
	public AlertList list(@RequestParam(required = false) String status) {
		List<AlertService.Alert> items = alerts.list(status);
		return new AlertList(items, items.size());
	}

	@PostMapping("/api/alerts/{id}/snooze")
	public AlertService.Alert snooze(@PathVariable long id, @RequestBody Snooze body) {
		return alerts.snooze(id, body.until());
	}

	@PostMapping("/api/alerts/scan")
	public Map<String, Integer> scan() {
		return Map.of("created", scanner.run());
	}

	@GetMapping("/api/briefing/today")
	public BriefingService.Briefing today() {
		return briefing.today();
	}

}
