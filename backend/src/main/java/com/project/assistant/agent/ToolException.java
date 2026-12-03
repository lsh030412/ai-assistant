package com.project.assistant.agent;

/** 도구 실패. 메시지는 화면에 그대로 보여도 되는 문장이다. */
class ToolException extends Exception {

	ToolException(String message) {
		super(message);
	}

}
