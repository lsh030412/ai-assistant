package com.project.assistant.gmail;

import java.util.List;

/** Gmail(readonly)과 구글 OAuth의 경계. 읽기만 있고 쓰기·발송 메서드는 없다. */
public interface GmailGateway {

	record Tokens(String refreshToken, String accessToken) {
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

}
