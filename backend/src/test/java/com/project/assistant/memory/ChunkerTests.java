package com.project.assistant.memory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class ChunkerTests {

	@Test
	void splitsWithOverlapAndKeepsSubstrings() {
		String text = "가나다라마바사아자차".repeat(130);

		List<String> chunks = Chunker.split(text);

		assertThat(chunks).hasSize(3).allSatisfy(chunk -> assertThat(text).contains(chunk));
		assertThat(chunks.get(0)).hasSize(600);
		assertThat(chunks.get(1)).startsWith(chunks.get(0).substring(500));
		assertThat(text).endsWith(chunks.get(2));
	}

	@Test
	void hugeTextIsCapped() {
		assertThat(Chunker.split("a".repeat(1_000_000))).hasSize(Chunker.MAX_CHUNKS);
	}

	@Test
	void shortAndBlankText() {
		assertThat(Chunker.split("짧은 글")).containsExactly("짧은 글");
		assertThat(Chunker.split("  \n ")).isEmpty();
		assertThat(Chunker.split(null)).isEmpty();
	}

	@Test
	void locatesTheOriginalSpanIgnoringWhitespace() {
		assertThat(RagService.locate("a 크라프트  상자는\n850원 b", "크라프트 상자는 850원")).isEqualTo("크라프트  상자는\n850원");
		assertThat(RagService.locate("본문", "없는 말")).isNull();
	}

}
