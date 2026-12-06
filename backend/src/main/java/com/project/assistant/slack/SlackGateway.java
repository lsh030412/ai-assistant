package com.project.assistant.slack;

import java.util.List;

/**
 * Slack과의 경계. 읽기 메서드와, 알림 채널에 글을 쓰는 {@link #postMessage} 하나뿐이다.
 * {@code postMessage}는 {@link SlackNotifier}만 부른다(테스트로 확인).
 */
public interface SlackGateway {

	/** @param threadTs 스레드의 첫 글 ts. 스레드가 아니면 null */
	record Message(String channel, String ts, String user, String text, String threadTs, boolean bot) {
		// bot: 봇이 쓴 글이거나 입장·퇴장 같은 시스템 글. 가져오지 않는다.
	}

	/** 봇 토큰이 설정돼 있는지 */
	boolean configured();

	/** Socket Mode에 쓰는 앱 토큰이 설정돼 있는지 */
	boolean socketConfigured();

	/** 워크스페이스 이름 */
	String workspace() throws SlackException;

	/** 채널의 최근 최상위 메시지, 최신순 */
	List<Message> history(String channel, int limit) throws SlackException;

	/** 스레드의 답글(첫 글 제외), 오래된 순 */
	List<Message> replies(String channel, String threadTs) throws SlackException;

	/** 사용자 표시 이름. 알 수 없으면 id를 돌려준다. */
	String userName(String userId);

	/** Socket Mode 연결 주소를 받는다(앱 토큰 사용). */
	String socketUrl() throws SlackException;

	/** 채널에 글을 쓴다. */
	void postMessage(String channel, String text) throws SlackException;

}
