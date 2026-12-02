package com.project.assistant.common;

import java.time.ZoneId;

/** 이 앱의 기준 시간대. 일정과 날짜 계산은 한국 시간(+09:00)이다. */
public final class Zones {

	public static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private Zones() {
	}

}
