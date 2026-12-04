package com.project.assistant.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

class PlannerDatesTests {

	@Test
	void givesThisAndNextWeekStartingMonday() {
		// 2026-12-04는 금요일. "다음 주 화요일"은 12-08이어야 한다.
		assertThat(Planner.dates(LocalDate.of(2026, 12, 4)))
			.startsWith("오늘: 2026-12-04(금)\n[이번 주] 2026-11-30(월), ")
			.contains("[다음 주] 2026-12-07(월), 2026-12-08(화), ")
			.endsWith("2026-12-13(일)\n");
	}

	@Test
	void sundayBelongsToTheWeekThatStartedOnMonday() {
		assertThat(Planner.dates(LocalDate.of(2026, 12, 6))).contains("[다음 주] 2026-12-07(월)");
	}

}
