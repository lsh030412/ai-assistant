package com.project.assistant;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** 모든 통합 테스트에서 실제 모델 대신 가짜 모델을 쓴다. CI에서 외부 호출이 일어나지 않게 한다. */
@TestConfiguration
public class FakeLlmConfig {

	@Bean
	@Primary
	FakeLlmGateway fakeLlmGateway() {
		return new FakeLlmGateway();
	}

	@Bean
	@Primary
	FakeLocalLlmGateway fakeLocalLlmGateway() {
		return new FakeLocalLlmGateway();
	}

	@Bean
	@Primary
	FakeOcrGateway fakeOcrGateway() {
		return new FakeOcrGateway();
	}

	@Bean
	@Primary
	FakeGmailGateway fakeGmailGateway() {
		return new FakeGmailGateway();
	}

	@Bean
	@Primary
	FakeSlackGateway fakeSlackGateway() {
		return new FakeSlackGateway();
	}

	@Bean
	@Primary
	FakeCalendarGateway fakeCalendarGateway() {
		return new FakeCalendarGateway();
	}

	@Bean
	@Primary
	FakeEmbeddingGateway fakeEmbeddingGateway() {
		return new FakeEmbeddingGateway();
	}

}
