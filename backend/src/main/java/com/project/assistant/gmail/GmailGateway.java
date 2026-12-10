package com.project.assistant.gmail;

import java.util.List;

/** Gmail과 구글 OAuth의 경계. 메일 읽기와, 사람이 누른 답장 보내기 하나만 있다. 메일함을 바꾸는 메서드는 없다. */
public interface GmailGateway {

	/** canSend: 동의 화면에서 보내기 권한까지 허용했는지 */
	record Tokens(String refreshToken, String accessToken, boolean canSend) {
	}

	boolean configured();

	String authUrl(String state);

	Tokens exchange(String code) throws GmailException;

	String accessToken(String refreshToken) throws GmailException;

	String emailAddress(String accessToken) throws GmailException;

	/** 검색식에 맞는 메시지 id, 최신순 */
	List<String> messageIds(String accessToken, String query, int max) throws GmailException;

	/** 메일 원본(RFC 822) */
	byte[] rawMessage(String accessToken, String id) throws GmailException;

	/** RFC 822 메일 한 통을 보낸다. */
	void send(String accessToken, byte[] raw) throws GmailException;

}
