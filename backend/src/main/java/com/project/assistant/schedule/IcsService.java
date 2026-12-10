package com.project.assistant.schedule;

import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.project.assistant.common.ApiException;

/** .ics 내보내기·가져오기. 같은 UID는 다시 넣지 않는다. */
@Service
public class IcsService {

	public static final long MAX_BYTES = 1024 * 1024;

	public record Result(int imported, int skippedDuplicates, int skipped) {
	}

	private final ScheduleStore store;

	private final JdbcTemplate jdbc;

	private final TaskOwners owners;

	public IcsService(ScheduleStore store, JdbcTemplate jdbc, TaskOwners owners) {
		this.owners = owners;
		this.store = store;
		this.jdbc = jdbc;
	}

	public String export() {
		return IcsCodec.write(store.registeredEvents());
	}

	@Transactional
	public Result importCalendar(byte[] content) {
		IcsCodec.Parsed parsed;
		try {
			parsed = IcsCodec.parse(new String(content, StandardCharsets.UTF_8));
		}
		catch (IllegalArgumentException ex) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID", "iCalendar(.ics) 파일이 아닙니다.");
		}
		int imported = 0;
		int duplicates = 0;
		for (IcsCodec.Item item : parsed.items()) {
			if (exists(item.uid())) {
				duplicates++;
				continue;
			}
			long id = store.insertEvent(item.title(), item.start(), item.end(), item.allDay(), item.location(),
					item.note(), "manual");
			jdbc.update("UPDATE events SET ics_uid = ? WHERE id = ?", item.uid(), id);
			owners.claimEvent(id, false);
			imported++;
		}
		return new Result(imported, duplicates, parsed.skipped());
	}

	/** 가져온 적이 있거나, 이 앱이 내보낸 일정인지. */
	private boolean exists(String uid) {
		if (jdbc.queryForObject("SELECT count(*) FROM events WHERE ics_uid = ?", Long.class, uid) > 0) {
			return true;
		}
		return store.registeredEvents().stream().anyMatch(e -> IcsCodec.uid(e.id()).equals(uid));
	}

}
