package com.project.assistant;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.project.assistant.llm.LlmException;
import com.project.assistant.llm.LlmGateway;

/** 테스트용 가짜 모델. 실제 호출을 하지 않고, 정해 둔 응답을 돌려주며 받은 입력을 기록한다. */
public class FakeLlmGateway implements LlmGateway {

	public static final String EMPTY_RESULT = "{\"category\":\"기타\",\"confidence\":0.9,\"summary\":\"요약\","
			+ "\"tasks\":[],\"events\":[],\"companies\":[],\"amounts\":[]}";

	@FunctionalInterface
	public interface Handler {

		String respond(String system, String user) throws LlmException;

	}

	public record Call(String system, String user) {
	}

	private volatile Handler handler = (system, user) -> EMPTY_RESULT;

	private final List<Call> calls = new CopyOnWriteArrayList<>();

	private final Map<String, LlmException> failingModels = new ConcurrentHashMap<>();

	public void failModel(String model, LlmException failure) {
		failingModels.put(model, failure);
	}

	public void respondWith(Handler handler) {
		this.handler = handler;
	}

	public void respondWith(String json) {
		this.handler = (system, user) -> json;
	}

	public void reset() {
		this.handler = (system, user) -> EMPTY_RESULT;
		calls.clear();
		failingModels.clear();
	}

	public List<Call> calls() {
		return calls;
	}

	@Override
	public String model() {
		return "fake-model";
	}

	@Override
	public String location() {
		return "cloud";
	}

	@Override
	public String complete(String system, String user) throws LlmException {
		calls.add(new Call(system, user));
		return handler.respond(system, user);
	}

	@Override
	public String complete(String model, String system, String user) throws LlmException {
		LlmException failure = failingModels.get(model);
		if (failure != null) {
			throw failure;
		}
		return complete(system, user);
	}

}
