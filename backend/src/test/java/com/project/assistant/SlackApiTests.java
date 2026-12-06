package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.project.assistant.common.Zones;
import com.project.assistant.slack.SlackGateway.Message;
import com.project.assistant.slack.SlackService;

import tools.jackson.databind.JsonNode;

/** 단계 11: Slack 입력(읽기)과 알림(쓰기 한 곳). */
class SlackApiTests extends ScheduleTestBase {

	@Autowired
	FakeSlackGateway slack;

	@Autowired
	SlackService slackService;

	@BeforeEach
	void clean() {
		slack.reset();
		jdbc.update("DELETE FROM documents WHERE source = 'slack'");
		jdbc.update("DELETE FROM alerts");
		jdbc.update("DELETE FROM slack_sent");
		jdbc.update("UPDATE slack_settings SET notify_enabled = FALSE");
	}

	private static Message human(String channel, String ts, String text) {
		return new Message(channel, ts, "U1", text, null, false);
	}

	private JsonNode waitReady(long id) throws Exception {
		JsonNode doc;
		long deadline = System.currentTimeMillis() + 15_000;
		do {
			Thread.sleep(50);
			doc = getJson("/api/documents/" + id);
		}
		while (!doc.path("status").asString().equals("READY") && System.currentTimeMillis() < deadline);
		return doc;
	}

	@Test
	void importsHumanMessagesOnceWithThreadRepliesAndSkipsBotsAndOtherChannels() throws Exception {
		slack.addHistory(new Message(FakeSlackGateway.INPUT, "1700000000.000100", "U1", "견적 부탁드립니다. 12/15까지 회신 바랍니다.",
				"1700000000.000100", false));
		slack.addReply(new Message(FakeSlackGateway.INPUT, "1700000000.000200", "U2", "단가는 850원입니다.",
				"1700000000.000100", false));
		slack.addHistory(new Message(FakeSlackGateway.INPUT, "1700000001.000100", "B1", "봇이 쓴 글", null, true));
		slack.addHistory(human("COTHER", "1700000002.000100", "다른 채널 글"));

		HttpResponse<String> first = post("/api/slack/sync", "");
		HttpResponse<String> second = post("/api/slack/sync", "");

		assertThat(first.statusCode()).isEqualTo(202);
		assertThat(JSON.readTree(first.body()).path("fetched").asInt()).isEqualTo(1);
		assertThat(JSON.readTree(second.body()).path("fetched").asInt()).isZero();
		assertThat(JSON.readTree(second.body()).path("skippedDuplicates").asInt()).isEqualTo(1);
		long id = jdbc.queryForObject("SELECT id FROM documents WHERE source = 'slack'", Long.class);
		JsonNode doc = waitReady(id);
		assertThat(doc.path("status").asString()).isEqualTo("READY");
		assertThat(doc.path("fileType").asString()).isEqualTo("slack_msg");
		assertThat(doc.path("title").asString()).startsWith("Slack: 견적 부탁드립니다");
		assertThat(doc.path("sender").asString()).isEqualTo("이름-U1");
		String raw = new String(sendBytes(request("/api/documents/" + id + "/original").GET()).body(),
				java.nio.charset.StandardCharsets.UTF_8);
		assertThat(raw).contains("[답글] 이름-U2: 단가는 850원입니다.");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM documents WHERE source = 'slack'", Long.class)).isEqualTo(1);
		assertThat(slack.posted()).isEmpty();
	}

	@Test
	void realtimeMessageIsImportedOnlyFromInputChannelByHumansAndOnlyOnce() throws Exception {
		slackService.receive(human(FakeSlackGateway.INPUT, "1700000010.000100", "실시간 글"));
		slackService.receive(human(FakeSlackGateway.INPUT, "1700000010.000100", "실시간 글"));
		slackService.receive(new Message(FakeSlackGateway.INPUT, "1700000011.000100", "U1", "답글", "1700000010.000100", false));
		slackService.receive(new Message(FakeSlackGateway.INPUT, "1700000012.000100", "B1", "봇", null, true));
		slackService.receive(human(FakeSlackGateway.NOTIFY, "1700000013.000100", "알림 채널 글"));

		assertThat(jdbc.queryForObject("SELECT count(*) FROM documents WHERE source = 'slack'", Long.class)).isEqualTo(1);
	}

	@Test
	void notConnectedGives409AndStatusSaysWhy() throws Exception {
		slack.setConfigured(false);

		HttpResponse<String> response = post("/api/slack/sync", "");

		assertThat(response.statusCode()).isEqualTo(409);
		assertThat(JSON.readTree(response.body()).path("code").asString()).isEqualTo("SLACK_NOT_CONNECTED");
		JsonNode status = getJson("/api/slack/status");
		assertThat(status.path("connected").asBoolean()).isFalse();
		assertThat(status.path("message").asString()).contains("토큰");
		assertThat(post("/api/slack/test", "").statusCode()).isEqualTo(409);
	}

	@Test
	void notificationsAreOffByDefaultAndSendEachAlertOnceWithMaskedEscapedText() throws Exception {
		LocalDate today = LocalDate.now(Zones.KST);
		HttpResponse<String> created = post("/api/tasks",
				"{\"title\":\"가나 <!channel> 010-1234-5678 견적\",\"due\":\"" + today + "\"}");
		assertThat(created.statusCode()).isEqualTo(201);

		assertThat(getJson("/api/settings/slack").path("notifyEnabled").asBoolean()).isFalse();
		post("/api/alerts/scan", "");
		Thread.sleep(300);
		assertThat(slack.posted()).isEmpty();

		HttpResponse<String> on = put("/api/settings/slack", "{\"notifyEnabled\":true}");
		assertThat(JSON.readTree(on.body()).path("notifyEnabled").asBoolean()).isTrue();
		assertThat(JSON.readTree(on.body()).path("notifyChannelConfigured").asBoolean()).isTrue();
		post("/api/alerts/scan", "");
		post("/api/alerts/scan", "");
		waitFor(1);

		assertThat(slack.posted()).hasSize(1);
		String text = slack.posted().get(0);
		assertThat(text).startsWith(FakeSlackGateway.NOTIFY + "|[마감 임박] ");
		assertThat(text).doesNotContain("010-1234-5678").doesNotContain("<!channel>").contains("&lt;!channel&gt;");
		JsonNode sent = getJson("/api/slack/sent").path("items");
		assertThat(sent).hasSize(1);
		assertThat(sent.get(0).path("kind").asString()).isEqualTo("ALERT");
		assertThat(sent.get(0).path("success").asBoolean()).isTrue();
		assertThat(sent.get(0).path("text").asString()).doesNotContain("010-1234-5678");
		assertThat(getJson("/api/alerts").path("items").get(0).has("slackNotifiedAt")).isTrue();
	}

	@Test
	void testAndBriefingSendOnlyWhenAskedAndFailuresAreRecorded() throws Exception {
		HttpResponse<String> test = post("/api/slack/test", "");
		assertThat(test.statusCode()).isEqualTo(200);
		assertThat(JSON.readTree(test.body()).path("kind").asString()).isEqualTo("TEST");

		HttpResponse<String> briefing = post("/api/slack/briefing", "");
		assertThat(briefing.statusCode()).isEqualTo(200);
		assertThat(JSON.readTree(briefing.body()).path("text").asString()).startsWith("[오늘 브리핑 ");
		assertThat(slack.posted()).hasSize(2).allMatch(p -> p.startsWith(FakeSlackGateway.NOTIFY + "|"));

		slack.failPosts();
		HttpResponse<String> failed = post("/api/slack/test", "");
		assertThat(failed.statusCode()).isEqualTo(502);
		assertThat(JSON.readTree(failed.body()).path("code").asString()).isEqualTo("SLACK_SEND_FAILED");
		JsonNode sent = getJson("/api/slack/sent").path("items");
		assertThat(sent).hasSize(3);
		assertThat(sent.get(0).path("success").asBoolean()).isFalse();
	}

	@Test
	void settingsNeedNotifyEnabled() throws Exception {
		assertThat(put("/api/settings/slack", "{}").statusCode()).isEqualTo(400);
	}

	private void waitFor(int count) throws InterruptedException {
		long deadline = System.currentTimeMillis() + 5_000;
		while (slack.posted().size() < count && System.currentTimeMillis() < deadline) {
			Thread.sleep(50);
		}
	}

	/** 앱이 Slack에 쓰는 곳은 SlackNotifier 하나뿐이다. 다른 곳에서 쓰기 호출이나 쓰기 API 이름이 나오면 안 된다. */
	@Test
	void onlyTheNotifierWritesToSlack() throws IOException {
		Path root = Path.of("src", "main", "java", "com", "project", "assistant");
		try (Stream<Path> files = Files.walk(root)) {
			for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
				String name = file.getFileName().toString();
				String code = Files.readString(file);
				if (!name.equals("SlackNotifier.java") && !name.equals("SlackGateway.java")
						&& !name.equals("HttpSlackGateway.java")) {
					assertThat(code).as(file.toString()).doesNotContain("postMessage");
				}
			}
		}
		String http = Files.readString(root.resolve("slack").resolve("HttpSlackGateway.java"));
		for (String forbidden : List.of("chat.update", "chat.delete", "reactions.add", "conversations.join",
				"conversations.invite", "files.upload", "chat.postEphemeral", "im.open", "conversations.open")) {
			assertThat(http).as(forbidden).doesNotContain(forbidden);
		}
		assertThat(http).containsOnlyOnce("chat.postMessage");
	}

}
