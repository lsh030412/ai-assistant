package com.project.assistant.understanding;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 모델이 돌려준 근거 문장이 원문에 있는지 확인한다.
 * 공백을 무시하고 그대로 들어 있으면 그 문장을 쓰고, 조금 고쳐 적었으면 원문에서 가장 비슷한 문장을 찾아
 * 유사도가 기준 이상일 때만 그 원문 문장으로 바꿔 돌려준다. 그 밖에는 비어 있다(저장하지 않는다).
 */
public final class EvidenceMatcher {

	private static final int MAX_EVIDENCE_CHARS = 500;

	private final String source;

	private final String normalizedSource;

	private final double minSimilarity;

	private final List<String> segments;

	public EvidenceMatcher(String source, double minSimilarity) {
		this.source = source;
		this.normalizedSource = strip(source);
		this.minSimilarity = minSimilarity;
		this.segments = segments(source);
	}

	public Optional<String> resolve(String evidence) {
		if (evidence == null || evidence.isBlank() || evidence.length() > MAX_EVIDENCE_CHARS) {
			return Optional.empty();
		}
		String needle = strip(evidence);
		if (needle.isEmpty()) {
			return Optional.empty();
		}
		if (normalizedSource.contains(needle)) {
			return Optional.of(evidence.strip());
		}
		String best = null;
		double bestScore = 0;
		for (String candidate : candidates()) {
			double score = similarity(strip(candidate), needle);
			if (score > bestScore) {
				bestScore = score;
				best = candidate;
			}
		}
		return bestScore >= minSimilarity && best != null ? Optional.of(best.strip()) : Optional.empty();
	}

	/** 한 문장과, 이어진 두 문장(모델이 두 문장을 합쳐 적는 경우) */
	private List<String> candidates() {
		List<String> list = new ArrayList<>(segments);
		for (int i = 0; i + 1 < segments.size(); i++) {
			list.add(segments.get(i) + " " + segments.get(i + 1));
		}
		return list;
	}

	private static List<String> segments(String text) {
		List<String> result = new ArrayList<>();
		for (String line : text.split("\\R")) {
			for (String sentence : line.split("(?<=[.!?。…])\\s+")) {
				if (sentence.strip().length() >= 4) {
					result.add(sentence.strip());
				}
			}
		}
		return result;
	}

	private static String strip(String s) {
		return s.replaceAll("\\s+", "");
	}

	/** 1 - 편집 거리 / 긴 쪽 길이 */
	static double similarity(String a, String b) {
		int max = Math.max(a.length(), b.length());
		if (max == 0) {
			return 1;
		}
		return 1.0 - (double) distance(a, b) / max;
	}

	private static int distance(String a, String b) {
		int[] prev = new int[b.length() + 1];
		int[] cur = new int[b.length() + 1];
		for (int j = 0; j <= b.length(); j++) {
			prev[j] = j;
		}
		for (int i = 1; i <= a.length(); i++) {
			cur[0] = i;
			for (int j = 1; j <= b.length(); j++) {
				int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
				cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
			}
			int[] tmp = prev;
			prev = cur;
			cur = tmp;
		}
		return prev[b.length()];
	}

	String source() {
		return source;
	}

}
