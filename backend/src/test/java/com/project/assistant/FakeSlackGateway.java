package com.project.assistant;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.project.assistant.slack.SlackException;
import com.project.assistant.slack.SlackGateway;

/** 테스트용 가짜 Slack. 실제 호출을 하지 않고, 보낸 글을 모아 둔다. */
public class FakeSlackGateway implements SlackGateway {

	public static final String INPUT = "CINPUT";

	public static final String NOTIFY = "CNOTIFY";

	private final List<Message> history = new ArrayList<>();

	private final List<Message> replies = new ArrayList<>();

	private final List<String> posted = Collections.synchronizedList(new ArrayList<>());

	private volatile boolean configured = true;

	private volatile boolean failPost;

	public synchronized void reset() {
		history.clear();
		replies.clear();
		posted.clear();
		configured = true;
		failPost = false;
	}

	public void setConfigured(boolean configured) {
		this.configured = configured;
	}

	public void failPosts() {
		failPost = true;
	}

	public synchronized void addHistory(Message message) {
		history.add(message);
	}

	public synchronized void addReply(Message message) {
		replies.add(message);
	}

	public List<String> posted() {
		return new ArrayList<>(posted);
	}

	@Override
	public boolean configured() {
		return configured;
	}

	@Override
	public boolean socketConfigured() {
		return false;
	}

	@Override
	public String workspace() {
		return "test-workspace";
	}

	@Override
	public synchronized List<Message> history(String channel, int limit) {
		List<Message> result = new ArrayList<>(history.stream().filter(m -> m.channel().equals(channel)).toList());
		Collections.reverse(result);
		return result;
	}

	@Override
	public synchronized List<Message> replies(String channel, String threadTs) {
		return replies.stream().filter(m -> m.channel().equals(channel) && threadTs.equals(m.threadTs())).toList();
	}

	@Override
	public String userName(String userId) {
		return "이름-" + userId;
	}

	@Override
	public String socketUrl() throws SlackException {
		throw new SlackException("테스트에서는 실시간 연결을 쓰지 않습니다.", true);
	}

	@Override
	public void postMessage(String channel, String text) throws SlackException {
		if (failPost) {
			throw new SlackException("거부", true);
		}
		posted.add(channel + "|" + text);
	}

}
