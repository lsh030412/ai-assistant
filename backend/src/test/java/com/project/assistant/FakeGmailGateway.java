package com.project.assistant;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.project.assistant.gmail.GmailException;
import com.project.assistant.gmail.GmailGateway;

/** 테스트용 가짜 Gmail. 실제 구글 호출을 하지 않는다. */
public class FakeGmailGateway implements GmailGateway {

	private final Map<String, byte[]> mails = new LinkedHashMap<>();

	private final List<byte[]> sent = new ArrayList<>();

	private volatile boolean expired;

	private volatile boolean readOnly;

	private volatile boolean sendFails;

	private volatile String lastQuery;

	public synchronized void reset() {
		mails.clear();
		sent.clear();
		expired = false;
		readOnly = false;
		sendFails = false;
		lastQuery = null;
	}

	public synchronized void add(String id, String eml) {
		mails.put(id, eml.getBytes(StandardCharsets.UTF_8));
	}

	public void expire() {
		expired = true;
	}

	public void grantReadOnly() {
		readOnly = true;
	}

	public void failSend() {
		sendFails = true;
	}

	public synchronized List<byte[]> sent() {
		return List.copyOf(sent);
	}

	public String lastQuery() {
		return lastQuery;
	}

	@Override
	public boolean configured() {
		return true;
	}

	@Override
	public String authUrl(String state) {
		return "https://auth.example/consent?state=" + state;
	}

	@Override
	public Tokens exchange(String code) throws GmailException {
		if (!code.equals("good-code")) {
			throw new GmailException("거부", true);
		}
		return new Tokens("refresh-secret", "access-secret", !readOnly);
	}

	@Override
	public String accessToken(String refreshToken) throws GmailException {
		if (expired) {
			throw new GmailException("구글 인증이 거부되었습니다(invalid_grant). 다시 연결해 주세요.", true);
		}
		return "access-secret";
	}

	@Override
	public String emailAddress(String accessToken) {
		return "tester@example.com";
	}

	@Override
	public synchronized List<String> messageIds(String accessToken, String query, int max) {
		lastQuery = query;
		List<String> ids = new ArrayList<>(mails.keySet());
		Collections.reverse(ids);
		return ids;
	}

	@Override
	public synchronized byte[] rawMessage(String accessToken, String id) {
		return mails.get(id);
	}

	@Override
	public synchronized void send(String accessToken, byte[] raw) throws GmailException {
		if (sendFails) {
			throw new GmailException("Gmail이 보내기를 거절했습니다(HTTP 500).", false);
		}
		sent.add(raw);
	}

}
