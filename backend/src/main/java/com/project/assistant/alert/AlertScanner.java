package com.project.assistant.alert;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.project.assistant.calendar.CalendarAccount;
import com.project.assistant.calendar.CalendarSync;

import jakarta.annotation.PreDestroy;

/** 주기 점검과 수동 점검. 구글 캘린더가 연결돼 있으면 먼저 동기화해 일정 알림이 최신이 되게 한다. */
@Component
public class AlertScanner {

	private static final Logger log = LoggerFactory.getLogger(AlertScanner.class);

	private final AlertService alerts;

	private final CalendarAccount account;

	private final CalendarSync calendar;

	private final long scanMinutes;

	private ScheduledExecutorService scheduler;

	public AlertScanner(AlertService alerts, CalendarAccount account, CalendarSync calendar,
			@Value("${app.alerts.scan-minutes}") long scanMinutes) {
		this.alerts = alerts;
		this.account = account;
		this.calendar = calendar;
		this.scanMinutes = scanMinutes;
	}

	/** @return 이번에 새로 ACTIVE가 된 알림 수 */
	public int run() {
		try {
			if (account.status().connected()) {
				calendar.sync();
			}
		}
		catch (RuntimeException ex) {
			log.warn("점검 전 구글 캘린더 동기화 실패: {}", ex.getMessage());
		}
		return alerts.scan();
	}

	@EventListener(ApplicationReadyEvent.class)
	void start() {
		if (scanMinutes <= 0) {
			return;
		}
		scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
			Thread thread = new Thread(runnable, "alert-scan");
			thread.setDaemon(true);
			return thread;
		});
		scheduler.scheduleWithFixedDelay(this::scheduled, 1, scanMinutes, TimeUnit.MINUTES);
	}

	private void scheduled() {
		try {
			run();
		}
		catch (RuntimeException ex) {
			log.warn("주기 점검 실패: {}", ex.getMessage());
		}
	}

	@PreDestroy
	void shutdown() {
		if (scheduler != null) {
			scheduler.shutdown();
		}
	}

}
