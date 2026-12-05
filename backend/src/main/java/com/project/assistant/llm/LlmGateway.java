package com.project.assistant.llm;

/**
 * 언어 모델 호출의 경계. 지금은 클라우드 구현({@link GroqLlmGateway}) 하나이고,
 * 로컬 모델(Ollama)은 이후 단계에서 같은 인터페이스로 추가한다.
 */
public interface LlmGateway {

	/** 응답을 캐시 키에 구분해 넣기 위한 모델 이름 */
	String model();

	/** 문서의 processedBy 값 (cloud, local) */
	String location();

	/**
	 * 시스템 지시와 사용자 입력을 보내고 JSON 문자열 응답을 받는다.
	 * 실패하면 {@link LlmException}. 다시 시도해 볼 만한 실패(한도·혼잡·시간 초과)인지는 예외가 알려 준다.
	 */
	String complete(String system, String user) throws LlmException;

	/** 예비 모델로 부를 때 쓴다. 모델을 고를 수 없는 구현은 자기 모델로 답한다. */
	default String complete(String model, String system, String user) throws LlmException {
		return complete(system, user);
	}

}
