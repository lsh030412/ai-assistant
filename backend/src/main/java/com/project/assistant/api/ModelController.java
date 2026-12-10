package com.project.assistant.api;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.project.assistant.llm.LlmLogStore;
import com.project.assistant.llm.LocalLlmGateway;
import com.project.assistant.llm.ModelSettings;

/** 계약의 모델 설정과 호출 로그 */
@RestController
public class ModelController {

	public record ModelDto(String mode, String localModel, boolean localAvailable, boolean cloudEnabled) {
	}

	public record ModelUpdate(String mode) {
	}

	public record LogList(List<LlmLogStore.Entry> items, long total) {
	}

	private final ModelSettings settings;

	private final LocalLlmGateway local;

	private final LlmLogStore logs;

	private final boolean cloudEnabled;

	public ModelController(ModelSettings settings, LocalLlmGateway local, LlmLogStore logs,
			@Value("${app.llm.cloud-enabled}") boolean cloudEnabled) {
		this.cloudEnabled = cloudEnabled;
		this.settings = settings;
		this.local = local;
		this.logs = logs;
	}

	@GetMapping("/api/settings/model")
	public ModelDto get() {
		return new ModelDto(cloudEnabled ? settings.mode() : "local", local.model(), local.available(), cloudEnabled);
	}

	@PutMapping("/api/settings/model")
	public ModelDto put(@RequestBody ModelUpdate body) {
		settings.update(body.mode());
		return get();
	}

	@GetMapping("/api/llm-logs")
	public LogList logs() {
		return new LogList(logs.latest(), logs.count());
	}

}
