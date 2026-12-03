package com.project.assistant;

import java.util.ArrayList;
import java.util.List;

import com.project.assistant.memory.EmbeddingException;
import com.project.assistant.memory.EmbeddingGateway;

/** 테스트용 임베딩. 글자 두 개씩의 빈도로 벡터를 만들어, 겹치는 글자가 많을수록 가깝다. */
public class FakeEmbeddingGateway implements EmbeddingGateway {

	private volatile boolean down;

	public void reset() {
		down = false;
	}

	public void goDown() {
		down = true;
	}

	@Override
	public String model() {
		return "fake-embedding";
	}

	@Override
	public List<float[]> embed(List<String> texts) throws EmbeddingException {
		if (down) {
			throw new EmbeddingException("로컬 임베딩 모델(Ollama)에 연결하지 못했습니다.");
		}
		List<float[]> vectors = new ArrayList<>();
		for (String text : texts) {
			float[] vector = new float[DIMENSIONS];
			vector[0] = 0.001f;
			for (int i = 0; i + 1 < text.length(); i++) {
				vector[Math.floorMod(text.substring(i, i + 2).hashCode(), DIMENSIONS)] += 1;
			}
			vectors.add(vector);
		}
		return vectors;
	}

}
