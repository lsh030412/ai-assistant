package com.project.assistant.llm;

/** 이 컴퓨터에서 도는 모델의 경계. 여기로 보낸 것은 밖으로 나가지 않는다. */
public interface LocalLlmGateway {

	String model();

	/** 지금 접속할 수 있고 그 모델이 있는지 */
	boolean available();

	String complete(String system, String user) throws LlmException;

}
