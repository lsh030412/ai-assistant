package com.project.assistant.gmail;

public class GmailException extends Exception {

	private final boolean rejected;

	/** @param rejected 승인이 만료·취소되어 다시 연결해야 하는 경우 */
	public GmailException(String message, boolean rejected) {
		super(message);
		this.rejected = rejected;
	}

	public boolean rejected() {
		return rejected;
	}

}
