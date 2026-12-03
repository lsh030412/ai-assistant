package com.project.assistant.ocr;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 글자 조각을 위치를 보고 줄로 묶는다. OCR이 돌려주는 순서는 왼쪽·오른쪽 단이 섞여
 * "품목 이름"과 "금액"이 떨어지므로, 기울기를 보정한 높이가 같은 조각을 한 줄로 만든다.
 */
final class LineAssembler {

	/** 조각의 왼쪽 위, 오른쪽 위 점과 높이 */
	record Piece(String text, double leftX, double leftY, double rightX, double rightY, double height) {
	}

	private record Placed(String text, double x, double y, double height) {
	}

	private LineAssembler() {
	}

	static String assemble(List<Piece> pieces) {
		if (pieces.isEmpty()) {
			return "";
		}
		// 폭이 넓은 조각의 윗변 기울기 중앙값을 문서의 기울기로 본다.
		List<Double> angles = pieces.stream()
			.filter(p -> p.rightX() - p.leftX() > p.height())
			.map(p -> Math.atan2(p.rightY() - p.leftY(), p.rightX() - p.leftX()))
			.sorted()
			.toList();
		double angle = angles.isEmpty() ? 0 : angles.get(angles.size() / 2);
		double sin = Math.sin(-angle);
		double cos = Math.cos(-angle);
		List<Placed> placed = new ArrayList<>();
		for (Piece p : pieces) {
			double cx = (p.leftX() + p.rightX()) / 2;
			double cy = (p.leftY() + p.rightY()) / 2 + p.height() / 2;
			placed.add(new Placed(p.text(), cx * cos - cy * sin, cx * sin + cy * cos, p.height()));
		}
		placed.sort(Comparator.comparingDouble(Placed::y));
		StringBuilder out = new StringBuilder();
		List<Placed> line = new ArrayList<>();
		for (Placed p : placed) {
			if (!line.isEmpty()) {
				double lineY = line.stream().mapToDouble(Placed::y).average().orElse(0);
				double height = Math.min(p.height(), line.get(line.size() - 1).height());
				if (p.y() - lineY > height * 0.6) {
					flush(out, line);
				}
			}
			line.add(p);
		}
		flush(out, line);
		return out.toString().strip();
	}

	private static void flush(StringBuilder out, List<Placed> line) {
		line.sort(Comparator.comparingDouble(Placed::x));
		out.append(String.join(" ", line.stream().map(Placed::text).toList())).append('\n');
		line.clear();
	}

}
