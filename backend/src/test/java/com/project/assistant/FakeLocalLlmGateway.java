package com.project.assistant;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.project.assistant.llm.LlmException;
import com.project.assistant.llm.LocalLlmGateway;

public class FakeLocalLlmGateway implements LocalLlmGateway {

	private final List<FakeLlmGateway.Call> calls = new CopyOnWriteArrayList<>();

	private volatile FakeLlmGateway.Handler handler;

	private volatile boolean down;

	public void respondWith(FakeLlmGateway.Handler handler) {
		this.handler = handler;
	}

	public void down() {
		this.down = true;
	}

	public void reset() {
		handler = null;
		down = false;
		calls.clear();
	}

	public List<FakeLlmGateway.Call> calls() {
		return calls;
	}

	@Override
	public String model() {
		return "fake-local";
	}

	@Override
	public boolean available() {
		return !down;
	}

	@Override
	public String complete(String system, String user) throws LlmException {
		if (down) {
			throw new LlmException("로컬 모델에 연결하지 못했습니다.", false);
		}
		calls.add(new FakeLlmGateway.Call(system, user));
		return handler == null ? "{}" : handler.respond(system, user);
	}

}
