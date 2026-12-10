package com.project.assistant.agent;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.project.assistant.auth.CurrentUser;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.project.assistant.common.ApiException;
import com.project.assistant.common.Zones;

import jakarta.annotation.PreDestroy;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 계획 저장, 승인(실행 요청), 순서대로 실행. 실행 중에 다시 계획하거나 단계를 더하지 않는다. */
@Service
public class AgentService implements SmartInitializingSingleton {

	private static final Logger log = LoggerFactory.getLogger(AgentService.class);

	private static final String INTERRUPTED = "서버가 꺼져 실행이 중단되었습니다.";

	private final JdbcTemplate jdbc;

	private final JsonMapper json;

	private final Planner planner;

	private final ToolRegistry tools;

	private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "plan-executor");
		thread.setDaemon(true);
		return thread;
	});

	public AgentService(JdbcTemplate jdbc, JsonMapper json, Planner planner, ToolRegistry tools) {
		this.jdbc = jdbc;
		this.json = json;
		this.planner = planner;
		this.tools = tools;
	}

	@PreDestroy
	void shutdown() {
		worker.shutdown();
	}

	/** 서버가 꺼져 RUNNING으로 남은 계획은 실패로 닫는다. 다시 실행하지 않는다(두 번 실행 방지). 요청을 받기 전에 한다. */
	@Override
	public void afterSingletonsInstantiated() {
		for (Long id : jdbc.queryForList("SELECT id FROM agent_plans WHERE status = 'RUNNING'", Long.class)) {
			List<Plan.Step> steps = new ArrayList<>(get(id).steps());
			steps.replaceAll(step -> switch (step.status()) {
				case "RUNNING" -> step.with("FAILED", null, INTERRUPTED);
				case "PENDING" -> step.with("SKIPPED", null, null);
				default -> step;
			});
			update(id, "FAILED", steps);
		}
	}

	public Plan create(String command) {
		Planner.Draft draft = planner.plan(command);
		long id = jdbc.queryForObject(
				"INSERT INTO agent_plans (command, status, message, steps, created_at) "
						+ "VALUES (?, 'PLANNED', ?, ?, ?) RETURNING id",
				Long.class, command, draft.message(), json.writeValueAsString(draft.steps()), OffsetDateTime.now());
		if (CurrentUser.id() != null) {
			jdbc.update("UPDATE agent_plans SET owner_id = ? WHERE id = ?", CurrentUser.id(), id);
		}
		return get(id);
	}

	public Plan get(long id) {
		Long me = CurrentUser.id();
		if (me != null && jdbc.queryForObject("SELECT count(*) FROM agent_plans WHERE id = ? AND owner_id <> ?",
				Long.class, id, me) > 0) {
			throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "계획을 찾을 수 없습니다.");
		}
		return jdbc.query("SELECT id, command, status, message, steps, created_at FROM agent_plans WHERE id = ?",
				(rs, row) -> new Plan(rs.getLong("id"), rs.getString("command"), rs.getString("status"),
						rs.getString("message"),
						rs.getObject("created_at", OffsetDateTime.class).atZoneSameInstant(Zones.KST).toOffsetDateTime(),
						json.readValue(rs.getString("steps"), new TypeReference<List<Plan.Step>>() {
						})),
				id).stream().findFirst().orElseThrow(
						() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "계획을 찾을 수 없습니다."));
	}

	/** 사용자의 승인. PLANNED인 계획을 한 번만 실행한다. */
	public Plan execute(long id) {
		Plan plan = get(id);
		if (plan.steps().isEmpty() || jdbc.update(
				"UPDATE agent_plans SET status = 'RUNNING' WHERE id = ? AND status = 'PLANNED'", id) != 1) {
			throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "실행할 수 없는 계획입니다.");
		}
		Plan running = get(id);
		Long me = CurrentUser.id();
		worker.execute(() -> {
			if (me != null) {
				CurrentUser.set(me);
			}
			try {
				run(id);
			}
			finally {
				CurrentUser.clear();
			}
		});
		return running;
	}

	private void run(long id) {
		try {
			List<Plan.Step> steps = new ArrayList<>(get(id).steps());
			boolean failed = false;
			for (int i = 0; i < steps.size(); i++) {
				if (failed) {
					steps.set(i, steps.get(i).with("SKIPPED", null, null));
					continue;
				}
				steps.set(i, steps.get(i).with("RUNNING", null, null));
				update(id, "RUNNING", steps);
				try {
					Plan.Result result = tools.run(steps.get(i), List.copyOf(steps.subList(0, i)));
					steps.set(i, steps.get(i).with("DONE", result, null));
				}
				catch (ToolException | ApiException ex) {
					steps.set(i, steps.get(i).with("FAILED", null, ex.getMessage()));
					failed = true;
				}
				catch (RuntimeException ex) {
					log.error("계획 {}의 {}번 단계에서 예상하지 못한 오류", id, i + 1, ex);
					steps.set(i, steps.get(i).with("FAILED", null, "실행 중 오류가 발생했습니다."));
					failed = true;
				}
				update(id, "RUNNING", steps);
			}
			update(id, failed ? "FAILED" : "DONE", steps);
		}
		catch (RuntimeException ex) {
			log.error("계획 {} 실행 실패", id, ex);
			jdbc.update("UPDATE agent_plans SET status = 'FAILED' WHERE id = ?", id);
		}
	}

	private void update(long id, String status, List<Plan.Step> steps) {
		jdbc.update("UPDATE agent_plans SET status = ?, steps = ? WHERE id = ?", status,
				json.writeValueAsString(steps), id);
	}

}
