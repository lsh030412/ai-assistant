package com.project.assistant.agent;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import com.project.assistant.api.ScheduleDtos;
import com.project.assistant.memory.RagService;
import com.project.assistant.schedule.ScheduleRules;

/** 계약의 Plan. */
public record Plan(long id, String command, String status, String message, OffsetDateTime createdAt, List<Step> steps) {

	/** 계약의 PlanStep */
	public record Step(int no, String tool, Map<String, Object> args, String status, Result result, String error) {

		Step with(String newStatus, Result newResult, String newError) {
			return new Step(no, tool, args, newStatus, newResult, newError);
		}

	}

	/** 계약의 PlanStepResult */
	public record Result(String summary, String answer, List<RagService.Citation> citations, List<DocRef> documents,
			TaskRef task, List<ScheduleDtos.EventDto> events, List<ScheduleRules.Slot> slots) {

		Result(String summary, String answer, List<RagService.Citation> citations, List<DocRef> documents,
				TaskRef task) {
			this(summary, answer, citations, documents, task, null, null);
		}

	}

	public record DocRef(long id, String title, String note) {
	}

	public record TaskRef(long id, String title, LocalDate due, boolean done, String origin) {
	}

}
