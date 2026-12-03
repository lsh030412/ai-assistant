package com.project.assistant.api;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.project.assistant.common.ApiException;
import com.project.assistant.memory.RagService;

/** 계약의 memory 태그. */
@RestController
public class MemoryController {

	private static final int MAX_QUESTION_CHARS = 500;

	public record AskRequest(String question) {
	}

	private final RagService rag;

	public MemoryController(RagService rag) {
		this.rag = rag;
	}

	@PostMapping("/api/memory/ask")
	public RagService.Answer ask(@RequestBody(required = false) AskRequest body) {
		String question = body == null || body.question() == null ? "" : body.question().strip();
		if (question.isEmpty() || question.length() > MAX_QUESTION_CHARS) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID", "질문은 1자 이상 500자 이하로 적어 주세요.");
		}
		return rag.ask(question);
	}

}
