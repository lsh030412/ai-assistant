package com.project.assistant.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.project.assistant.calendar.CalendarSync;
import com.project.assistant.common.ApiException;
import com.project.assistant.schedule.EventRow;
import com.project.assistant.schedule.IcsService;
import com.project.assistant.schedule.ScheduleRules;
import com.project.assistant.schedule.ScheduleService;
import com.project.assistant.schedule.ScheduleStore;

/** 계약의 schedule 태그 중 일정·할 일·빈 시간·.ics. 구글 연동은 {@link CalendarController}. */
@RestController
public class ScheduleController {

	public record EventList(List<ScheduleDtos.EventDto> items, long total) {
	}

	public record TaskList(List<ScheduleDtos.TaskDto> items, long total) {
	}

	private final ScheduleService schedule;

	private final ScheduleStore store;

	private final IcsService ics;

	private final CalendarSync google;

	public ScheduleController(ScheduleService schedule, ScheduleStore store, IcsService ics, CalendarSync google) {
		this.google = google;
		this.schedule = schedule;
		this.store = store;
		this.ics = ics;
	}

	@GetMapping("/api/events")
	public EventList events(@RequestParam(required = false) String from, @RequestParam(required = false) String to) {
		List<EventRow> registered = store.registeredEvents();
		List<ScheduleDtos.EventDto> items = schedule.events(from, to)
			.stream()
			.map(e -> ScheduleDtos.event(e, registered))
			.toList();
		return new EventList(items, items.size());
	}

	@PostMapping("/api/events")
	public ResponseEntity<ScheduleDtos.EventDto> createEvent(@RequestBody ScheduleService.EventInput body) {
		return ResponseEntity.status(HttpStatus.CREATED).body(pushed(schedule.create(body).id()));
	}

	@PutMapping("/api/events/{id}")
	public ScheduleDtos.EventDto updateEvent(@PathVariable long id, @RequestBody ScheduleService.EventInput body) {
		return pushed(schedule.update(id, body).id());
	}

	@DeleteMapping("/api/events/{id}")
	public ResponseEntity<Void> deleteEvent(@PathVariable long id) {
		schedule.delete(id);
		google.push(id);
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/api/tasks")
	public TaskList tasks(@RequestParam(required = false) Boolean done) {
		List<ScheduleDtos.TaskDto> items = schedule.tasks(done).stream().map(ScheduleDtos::task).toList();
		return new TaskList(items, items.size());
	}

	@PostMapping("/api/tasks")
	public ResponseEntity<ScheduleDtos.TaskDto> createTask(@RequestBody ScheduleService.TaskInput body) {
		return ResponseEntity.status(HttpStatus.CREATED).body(ScheduleDtos.task(schedule.createTask(body)));
	}

	@PutMapping("/api/tasks/{id}")
	public ScheduleDtos.TaskDto updateTask(@PathVariable long id, @RequestBody ScheduleService.TaskInput body) {
		return ScheduleDtos.task(schedule.updateTask(id, body));
	}

	@DeleteMapping("/api/tasks/{id}")
	public ResponseEntity<Void> deleteTask(@PathVariable long id) {
		schedule.deleteTask(id);
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/api/calendar/free-slots")
	public Map<String, List<ScheduleRules.Slot>> freeSlots(@RequestParam(required = false) String minutes,
			@RequestParam(required = false) String from, @RequestParam(required = false) String to) {
		Integer length = null;
		if (minutes != null && minutes.matches("\\d{1,4}")) {
			length = Integer.valueOf(minutes);
		}
		return Map.of("items", schedule.freeSlots(length, ScheduleService.time(from, "from"),
				ScheduleService.time(to, "to")));
	}

	@GetMapping("/api/calendar/export.ics")
	public ResponseEntity<byte[]> export() {
		return ResponseEntity.ok()
			.contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
			.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"events.ics\"")
			.body(ics.export().getBytes(StandardCharsets.UTF_8));
	}

	@PostMapping(path = "/api/calendar/import.ics", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public IcsService.Result importIcs(@RequestParam("file") MultipartFile file) throws IOException {
		if (file.getSize() > IcsService.MAX_BYTES) {
			throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "파일이 너무 큽니다. 최대 1MB입니다.");
		}
		return ics.importCalendar(file.getBytes());
	}

	/** 구글에 바로 쓴 뒤의 상태를 돌려준다. */
	private ScheduleDtos.EventDto pushed(long id) {
		google.push(id);
		EventRow event = store.event(id).orElseThrow();
		return ScheduleDtos.event(event, store.registeredEvents());
	}

}
