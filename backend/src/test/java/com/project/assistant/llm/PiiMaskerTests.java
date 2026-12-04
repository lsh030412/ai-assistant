package com.project.assistant.llm;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 마스킹 누락 점검 샘플. 번호는 모두 지어낸 것이다. */
class PiiMaskerTests {

	@Test
	void numbersAndAddressesAreHiddenAndRestored() {
		String text = "주민 900101-1234567, 카드 1234-5678-9012-3456 / 1234 5678 9012 3456, 계좌 110-123-456789, "
				+ "계좌2 3333-01-1234567, 전화 010-1234-5678, 01012345678, 02-345-6789, +82 10-1234-5678, "
				+ "메일 buyer.kim@garam.example";
		PiiMasker masker = new PiiMasker();

		String masked = masker.mask(text);

		assertThat(masked).doesNotContain("900101", "9012", "456789", "1234567", "1234-5678", "01012345678", "345-6789",
				"@garam");
		assertThat(masker.restore(masked)).isEqualTo(text);
	}

	@Test
	void datesTimesAndAmountsStay() {
		String text = "2026-12-04 15:00~16:00, 12/15 납품, 1,200,000원, 300개, 2026.12.04";
		assertThat(new PiiMasker().mask(text)).isEqualTo(text);
	}

	@Test
	void sameValueGetsTheSamePlaceholder() {
		PiiMasker masker = new PiiMasker();
		assertThat(masker.mask("a@b.example / a@b.example")).isEqualTo("[메일1] / [메일1]");
		assertThat(masker.count()).isEqualTo(1);
	}

	@Test
	void sensitiveMeansPersonalNumbersOrKeywordsButNotPhones() {
		assertThat(SensitivityClassifier.sensitive("입금 계좌 110-123-456789")).isTrue();
		assertThat(SensitivityClassifier.sensitive("12월 급여 명세")).isTrue();
		assertThat(SensitivityClassifier.sensitive("카드 1234-5678-9012-3456")).isTrue();
		assertThat(SensitivityClassifier.sensitive("연락처 010-1234-5678, a@b.example, 2026-12-04 방문")).isFalse();
		assertThat(SensitivityClassifier.sensitive("트레이 100개 단가 문의")).isFalse();
	}

}
