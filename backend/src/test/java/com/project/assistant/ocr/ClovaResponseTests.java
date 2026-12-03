package com.project.assistant.ocr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/** CLOVA 응답 읽기와 줄 묶기. 외부 호출은 없다. */
class ClovaResponseTests {

	private final ClovaOcrGateway gateway = new ClovaOcrGateway(JsonMapper.builder().build(), "", "", 5);

	/** 왼쪽 위 (x,y)에서 폭 w, 높이 30인 조각을 degrees만큼 기울인 응답 필드 */
	private static String field(String text, double x, double y, double w, double degrees) {
		double a = Math.toRadians(degrees);
		StringBuilder v = new StringBuilder();
		for (double[] p : new double[][] { { x, y }, { x + w, y }, { x + w, y + 30 }, { x, y + 30 } }) {
			v.append(v.isEmpty() ? "" : ",")
				.append("{\"x\":" + (p[0] * Math.cos(a) - p[1] * Math.sin(a)))
				.append(",\"y\":" + (p[0] * Math.sin(a) + p[1] * Math.cos(a)) + "}");
		}
		return "{\"inferText\":\"" + text + "\",\"boundingPoly\":{\"vertices\":[" + v + "]}}";
	}

	private static String response(double degrees) {
		List<String> fields = new ArrayList<>();
		// 오른쪽 단이 먼저 오는 순서로 준다
		fields.add(field("49,091", 450, 100, 90, degrees));
		fields.add(field("4,909", 450, 140, 80, degrees));
		fields.add(field("공급가액", 30, 101, 110, degrees));
		fields.add(field("부가세", 30, 141, 80, degrees));
		return "{\"images\":[{\"inferResult\":\"SUCCESS\",\"fields\":[" + String.join(",", fields) + "]}]}";
	}

	@Test
	void piecesOnTheSameRowBecomeOneLine() throws Exception {
		assertThat(gateway.parse(response(0))).isEqualTo("공급가액 49,091\n부가세 4,909");
	}

	@Test
	void tiltedImageIsStillGroupedByRow() throws Exception {
		assertThat(gateway.parse(response(4))).isEqualTo("공급가액 49,091\n부가세 4,909");
		assertThat(gateway.parse(response(-4))).isEqualTo("공급가액 49,091\n부가세 4,909");
	}

	@Test
	void failedResultAndMissingSettingsAreReported() {
		assertThatThrownBy(() -> gateway.parse("{\"images\":[{\"inferResult\":\"FAILURE\"}]}"))
			.isInstanceOf(OcrException.class);
		assertThatThrownBy(() -> gateway.read(new byte[] { 1 }, "png")).isInstanceOf(OcrException.class)
			.hasMessageContaining("설정이 없습니다");
	}

}
