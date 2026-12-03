package com.project.assistant.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.project.assistant.agent.AgentService;
import com.project.assistant.agent.Plan;
import com.project.assistant.common.ApiException;

/** 계약의 agent 태그. */
@RestController
public class AgentController {

	public record PlanRequest(String command) {
	}

	private final AgentService agent;

	public AgentController(AgentService agent) {
		this.agent = agent;
	}

	@PostMapping("/api/agent/plans")
	public ResponseEntity<Plan> create(@RequestBody(required = false) PlanRequest body) {
		String command = body == null || body.command() == null ? "" : body.command().strip();
		if (command.isEmpty() || command.length() > 500) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID", "명령은 1자 이상 500자 이하로 적어 주세요.");
		}
		return ResponseEntity.status(HttpStatus.CREATED).body(agent.create(command));
	}

	@GetMapping("/api/agent/plans/{id}")
	public Plan get(@PathVariable long id) {
		return agent.get(id);
	}

	@PostMapping("/api/agent/plans/{id}/execute")
	public ResponseEntity<Plan> execute(@PathVariable long id) {
		return ResponseEntity.status(HttpStatus.ACCEPTED).body(agent.execute(id));
	}

}
