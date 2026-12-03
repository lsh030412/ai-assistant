package com.project.assistant.memory;

import java.util.List;

/** 검색용 임베딩 모델의 경계. 글은 로컬 모델에만 보낸다. */
public interface EmbeddingGateway {

	int DIMENSIONS = 1024;

	String model();

	/** 입력과 같은 순서로 벡터를 돌려준다. */
	List<float[]> embed(List<String> texts) throws EmbeddingException;

}
