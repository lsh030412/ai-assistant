package com.project.assistant.understanding;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ShortDateTests {

	@Test
	void twoDigitYearWithTimeIsReadAsYearMonthDay() {
		assertThat(PromptBuilder.expandShortDates("거래일시: 25/09/21 15:47:32")).isEqualTo("거래일시: 2025-09-21 15:47:32");
	}

	@Test
	void otherNumbersAreLeftAlone() {
		for (String text : new String[] { "2025/09/21 15:47", "25/13/01 10:00", "25/09/21", "125/09/21 10:00" }) {
			assertThat(PromptBuilder.expandShortDates(text)).isEqualTo(text);
		}
	}

}
