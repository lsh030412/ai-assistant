package com.project.assistant.ocr;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class LocalOcrGatewayTests {

	private final LocalOcrGateway gateway = new LocalOcrGateway(JsonMapper.builder().build(), "http://127.0.0.1:18090", 60);

	@Test
	void parsesFieldsAndAssemblesLines() throws OcrException {
		String response = """
				{
				  "fields": [
				    {"text": "새봄공방", "score": 0.99, "vertices": [{"x": 10, "y": 10}, {"x": 90, "y": 10}, {"x": 90, "y": 30}, {"x": 10, "y": 30}]},
				    {"text": "합계", "score": 0.98, "vertices": [{"x": 10, "y": 60}, {"x": 50, "y": 60}, {"x": 50, "y": 80}, {"x": 10, "y": 80}]},
				    {"text": "15,000원", "score": 0.97, "vertices": [{"x": 150, "y": 61}, {"x": 220, "y": 61}, {"x": 220, "y": 81}, {"x": 150, "y": 81}]}
				  ]
				}
				""";

		String assembled = gateway.parse(response);

		assertThat(assembled).isEqualTo("새봄공방\n합계 15,000원");
	}

}
