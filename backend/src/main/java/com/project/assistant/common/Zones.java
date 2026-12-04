package com.project.assistant.common;

import java.time.OffsetDateTime;
import java.time.ZoneId;

/** 이 앱의 기준 시간대. 일정과 날짜 계산은 한국 시간(+09:00)이다. */
public final class Zones {

	public static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private Zones() {
	}

	/** 같은 순간을 한국 시간으로. 저장했다가 다시 읽은 값은 UTC가 되므로 응답 객체에서 맞춘다. */
	public static OffsetDateTime kst(OffsetDateTime time) {
		return time == null ? null : time.atZoneSameInstant(KST).toOffsetDateTime();
	}

}
