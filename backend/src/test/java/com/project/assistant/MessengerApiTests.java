package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;

/** 메신저 버전의 기본 설정(로그인 필요, 클라우드 끔)에서 로그인, 방 권한, 대화 정리를 본다. */
class MessengerApiTests extends ApiTestSupport {

	private static final String ANSWER = """
			{"category":"일정/약속","confidence":0.9,"summary":"금요일 3시에 재고 정리를 한다.","tasks":[],"events":[],
			 "companies":[],"amounts":[],"needs_reply":false,"reply_draft":null,"receipt":null}""";

	@DynamicPropertySource
	static void messengerDefaults(DynamicPropertyRegistry registry) {
		registry.add("app.auth.required", () -> "true");
		registry.add("app.llm.cloud-enabled", () -> "false");
		registry.add("app.chat.analyze-idle-seconds", () -> "1");
	}

	@BeforeEach
	void emptyMessenger() {
		jdbc.update("DELETE FROM chat_rooms WHERE kind <> 'ALL'");
		jdbc.update("DELETE FROM chat_messages");
		jdbc.update("DELETE FROM users");
		localLlm.respondWith((system, user) -> ANSWER);
	}

	/** 쿠키를 따로 갖는 한 사람의 브라우저 */
	private final class Browser {

		private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

		HttpResponse<String> get(String path) throws Exception {
			return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
		}

		HttpResponse<String> post(String path, String json) throws Exception {
			return client.send(request(path).header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(json))
				.build(), HttpResponse.BodyHandlers.ofString());
		}

		HttpResponse<String> put(String path, String json) throws Exception {
			return client.send(request(path).header("Content-Type", "application/json")
				.PUT(HttpRequest.BodyPublishers.ofString(json))
				.build(), HttpResponse.BodyHandlers.ofString());
		}

		HttpResponse<String> upload(long room, String filename, String content) throws Exception {
			String body = String.join("\r\n", "--B",
					"Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"",
					"Content-Type: application/octet-stream", "", content, "--B--", "");
			return client.send(request("/api/chat/rooms/" + room + "/files")
				.header("Content-Type", "multipart/form-data; boundary=B")
				.POST(HttpRequest.BodyPublishers.ofString(body))
				.build(), HttpResponse.BodyHandlers.ofString());
		}

	}

	private static String account(String id, String name) {
		return "{\"loginId\":\"%s\",\"name\":\"%s\",\"password\":\"password-1234\"}".formatted(id, name);
	}

	private static JsonNode json(HttpResponse<String> response) {
		return JSON.readTree(response.body());
	}

	private Browser admin() throws Exception {
		Browser admin = new Browser();
		assertThat(admin.post("/api/auth/setup", account("boss", "김대표")).statusCode()).isEqualTo(201);
		return admin;
	}

	private Browser member(Browser admin, String id, String name) throws Exception {
		assertThat(admin.post("/api/auth/users", account(id, name)).statusCode()).isEqualTo(201);
		Browser browser = new Browser();
		assertThat(browser.post("/api/auth/login", account(id, name)).statusCode()).isEqualTo(200);
		return browser;
	}

	private long userId(Browser browser) throws Exception {
		return json(browser.get("/api/auth/status")).path("user").path("id").asLong();
	}

	@Test
	void 로그인해야_쓸_수_있고_첫_계정만_스스로_만든다() throws Exception {
		Browser nobody = new Browser();
		assertThat(nobody.get("/api/documents").statusCode()).isEqualTo(401);
		assertThat(nobody.get("/api/chat/rooms").statusCode()).isEqualTo(401);
		assertThat(nobody.get("/api/health").statusCode()).isEqualTo(200);
		assertThat(json(nobody.get("/api/auth/status")).path("setupNeeded").asBoolean()).isTrue();

		Browser admin = admin();
		assertThat(admin.get("/api/documents").statusCode()).isEqualTo(200);
		assertThat(nobody.post("/api/auth/setup", account("intruder", "침입자")).statusCode()).isEqualTo(409);
		assertThat(nobody.post("/api/auth/login", "{\"loginId\":\"boss\",\"password\":\"wrong-password\"}").statusCode())
			.isEqualTo(401);

		Browser staff = member(admin, "minsu", "민수");
		assertThat(staff.post("/api/auth/users", account("other", "다른사람")).statusCode()).isEqualTo(403);
		assertThat(staff.post("/api/auth/logout", "").statusCode()).isEqualTo(204);
		assertThat(staff.get("/api/documents").statusCode()).isEqualTo(401);
	}

	@Test
	void 방의_멤버가_아니면_보지도_쓰지도_못한다() throws Exception {
		Browser admin = admin();
		Browser minsu = member(admin, "minsu", "민수");
		Browser jiyoung = member(admin, "jiyoung", "지영");

		HttpResponse<String> created = admin.post("/api/chat/rooms", "{\"memberIds\":[%d]}".formatted(userId(minsu)));
		assertThat(created.statusCode()).isEqualTo(201);
		assertThat(json(created).path("name").asString()).isEqualTo("민수");
		long room = json(created).path("id").asLong();
		// 같은 상대와의 1:1 방은 하나다.
		assertThat(json(minsu.post("/api/chat/rooms", "{\"memberIds\":[%d]}".formatted(userId(admin)))).path("id").asLong())
			.isEqualTo(room);
		assertThat(admin.post("/api/chat/rooms/" + room + "/messages", "{\"body\":\"둘만 보는 말\"}").statusCode())
			.isEqualTo(201);

		assertThat(json(minsu.get("/api/chat/rooms/" + room + "/messages")).path("items").get(0).path("body").asString())
			.isEqualTo("둘만 보는 말");
		assertThat(jiyoung.get("/api/chat/rooms/" + room + "/messages").statusCode()).isEqualTo(404);
		assertThat(jiyoung.post("/api/chat/rooms/" + room + "/messages", "{\"body\":\"끼어들기\"}").statusCode())
			.isEqualTo(404);
		assertThat(jiyoung.post("/api/chat/rooms/" + room + "/analyze", "").statusCode()).isEqualTo(404);
		assertThat(jiyoung.get("/api/chat/rooms").body()).doesNotContain("둘만");
	}

	@Test
	void 대화가_멈추면_로컬_모델로_정리하고_일대일은_누를_때만_한다() throws Exception {
		Browser admin = admin();
		Browser minsu = member(admin, "minsu", "민수");
		long everyone = json(admin.get("/api/chat/rooms")).path("items").get(0).path("id").asLong();
		long direct = json(admin.post("/api/chat/rooms", "{\"memberIds\":[%d]}".formatted(userId(minsu)))).path("id")
			.asLong();
		admin.post("/api/chat/rooms/" + direct + "/messages", "{\"body\":\"연봉 얘기 좀 하죠\"}");
		admin.post("/api/chat/rooms/" + everyone + "/messages", "{\"body\":\"금요일 3시에 재고 정리합시다\"}");

		long documentId = 0;
		for (int i = 0; i < 100 && documentId == 0; i++) {
			Thread.sleep(100);
			documentId = json(minsu.get("/api/chat/rooms/" + everyone + "/messages")).path("items").get(0)
				.path("documentId").asLong(0);
		}
		assertThat(documentId).isPositive();
		JsonNode document = null;
		for (int i = 0; i < 100; i++) {
			document = json(admin.get("/api/documents/" + documentId));
			if (document.path("status").asString().equals("READY") || document.path("status").asString().equals("FAILED")) {
				break;
			}
			Thread.sleep(100);
		}
		assertThat(document.path("status").asString()).isEqualTo("READY");
		assertThat(document.path("title").asString()).isEqualTo("메신저: 전체");
		assertThat(document.path("processedBy").asString()).isEqualTo("local");
		assertThat(llm.calls()).isEmpty();
		assertThat(localLlm.calls()).anySatisfy(call -> assertThat(call.user()).contains("사내 메신저 대화", "[김대표]",
				"금요일 3시에 재고 정리합시다"));

		assertThat(json(admin.get("/api/chat/rooms/" + direct + "/messages")).path("items").get(0).has("documentId"))
			.isFalse();
		assertThat(admin.post("/api/chat/rooms/" + direct + "/analyze", "").statusCode()).isEqualTo(202);
		assertThat(admin.post("/api/chat/rooms/" + direct + "/analyze", "").statusCode()).isEqualTo(409);
	}

	@Test
	void 할_일은_맡은_사람에게만_보이고_일정은_모두에게_보인다() throws Exception {
		Browser admin = admin();
		Browser minsu = member(admin, "minsu", "민수");
		Browser jiyoung = member(admin, "jiyoung", "지영");
		localLlm.respondWith((system, user) -> """
				{"category":"일정/약속","confidence":0.9,"summary":"회의와 할 일","companies":[],"amounts":[],
				 "tasks":[{"title":"견적서 보내기","due":null,"evidence":"지영님 견적서 보내 주세요"},
				          {"title":"발주 넣기","due":null,"evidence":"발주는 제가 넣을게요"}],
				 "events":[{"title":"팀 미팅","start":"2026-12-11T15:00","end":null,"all_day":true,"location":null,
				            "evidence":"내일 3시에 팀 미팅합니다"}],
				 "needs_reply":false,"reply_draft":null,"receipt":null}""");
		long everyone = json(admin.get("/api/chat/rooms")).path("items").get(0).path("id").asLong();
		admin.post("/api/chat/rooms/" + everyone + "/messages", "{\"body\":\"내일 3시에 팀 미팅합니다\"}");
		admin.post("/api/chat/rooms/" + everyone + "/messages", "{\"body\":\"지영님 견적서 보내 주세요\"}");
		minsu.post("/api/chat/rooms/" + everyone + "/messages", "{\"body\":\"발주는 제가 넣을게요\"}");
		long documentId = json(admin.post("/api/chat/rooms/" + everyone + "/analyze", "")).path("documentId").asLong();
		for (int i = 0; i < 100
				&& !json(admin.get("/api/documents/" + documentId)).path("status").asString().equals("READY"); i++) {
			Thread.sleep(100);
		}

		assertThat(jiyoung.get("/api/approvals?type=task").body()).contains("견적서 보내기").doesNotContain("발주 넣기");
		assertThat(minsu.get("/api/approvals?type=task").body()).contains("발주 넣기").doesNotContain("견적서 보내기");
		assertThat(admin.get("/api/approvals?type=task").body()).doesNotContain("견적서 보내기", "발주 넣기");
		assertThat(minsu.get("/api/documents/" + documentId).body()).contains("팀 미팅", "발주 넣기");
		for (Browser anyone : List.of(admin, minsu, jiyoung)) {
			// 종일이라고 잘못 답해도 적힌 시각은 남는다.
			assertThat(anyone.get("/api/approvals?type=event").body()).contains("팀 미팅", "2026-12-11T15:00:00+09:00");
		}

		long jiyoungs = json(jiyoung.get("/api/approvals?type=task")).path("items").get(0).path("id").asLong();
		assertThat(minsu.post("/api/approvals/" + jiyoungs + "/approve", "").statusCode()).isEqualTo(404);
		assertThat(jiyoung.post("/api/approvals/" + jiyoungs + "/approve", "").statusCode()).isEqualTo(200);
		assertThat(jiyoung.get("/api/tasks").body()).contains("견적서 보내기");
		assertThat(minsu.get("/api/tasks").body()).doesNotContain("견적서 보내기");

		assertThat(minsu.post("/api/tasks", "{\"title\":\"민수만의 메모\"}").statusCode()).isEqualTo(201);
		assertThat(minsu.get("/api/tasks").body()).contains("민수만의 메모");
		assertThat(jiyoung.get("/api/tasks").body()).doesNotContain("민수만의 메모");
	}

	@Test
	void 일대일에서_나온_것은_그_방_사람만_보고_일정은_공유해야_보인다() throws Exception {
		Browser admin = admin();
		Browser minsu = member(admin, "minsu", "민수");
		Browser jiyoung = member(admin, "jiyoung", "지영");
		localLlm.respondWith((system, user) -> """
				{"category":"일정/약속","confidence":0.9,"summary":"둘만의 면담","companies":[],"amounts":[],
				 "tasks":[{"title":"지영에게 알릴 서류","due":null,"evidence":"지영님 몰래 면담합시다"}],
				 "events":[{"title":"면담","start":"2026-12-11T15:00","end":null,"all_day":false,"location":null,
				            "evidence":"지영님 몰래 면담합시다"}],
				 "needs_reply":false,"reply_draft":null,"receipt":null}""");
		long room = json(admin.post("/api/chat/rooms", "{\"memberIds\":[%d]}".formatted(userId(minsu)))).path("id")
			.asLong();
		admin.post("/api/chat/rooms/" + room + "/messages", "{\"body\":\"지영님 몰래 면담합시다\"}");
		long documentId = json(admin.post("/api/chat/rooms/" + room + "/analyze", "")).path("documentId").asLong();
		for (int i = 0; i < 100
				&& !json(admin.get("/api/documents/" + documentId)).path("status").asString().equals("READY"); i++) {
			Thread.sleep(100);
		}

		assertThat(minsu.get("/api/documents/" + documentId).body()).contains("몰래 면담");
		assertThat(jiyoung.get("/api/documents/" + documentId).statusCode()).isEqualTo(404);
		assertThat(jiyoung.get("/api/documents/" + documentId + "/original").statusCode()).isEqualTo(404);
		assertThat(jiyoung.post("/api/documents/" + documentId + "/reprocess", "").statusCode()).isEqualTo(404);
		assertThat(jiyoung.get("/api/documents").body()).doesNotContain("\"id\":" + documentId + ",");
		// 이름이 불렸어도 방에 없으면 담당자가 되지 않는다.
		assertThat(jiyoung.get("/api/approvals").body()).doesNotContain("몰래", "서류", "면담");
		assertThat(jiyoung.get("/api/actions").body()).doesNotContain("서류", "면담");

		long event = json(minsu.get("/api/approvals?type=event")).path("items").get(0).path("id").asLong();
		assertThat(minsu.post("/api/approvals/" + event + "/approve", "").statusCode()).isEqualTo(200);
		assertThat(jiyoung.get("/api/events").body()).doesNotContain("면담");
		assertThat(admin.get("/api/events").body()).contains("몰래 면담");
		JsonNode made = json(minsu.get("/api/events")).path("items").get(0);
		assertThat(made.path("shared").asBoolean()).isFalse();
		// 공유하면 제목과 시각은 보이고 대화 문장은 계속 안 보인다.
		assertThat(minsu.put("/api/events/" + made.path("id").asLong(),
				"{\"title\":\"면담\",\"start\":\"2026-12-11T15:00:00+09:00\",\"shared\":true}").statusCode())
			.isEqualTo(200);
		assertThat(jiyoung.get("/api/events").body()).contains("면담").doesNotContain("몰래");
		assertThat(jiyoung.get("/api/tasks").body()).doesNotContain("서류");
		assertThat(jiyoung.get("/api/alerts").body()).doesNotContain("몰래");
	}

	@Test
	void 직접_만든_일정은_본인만_보고_공유한_것은_모두가_본다() throws Exception {
		Browser admin = admin();
		Browser minsu = member(admin, "minsu", "민수");
		String start = "\"start\":\"2026-12-15T10:00:00+09:00\"";
		HttpResponse<String> own = minsu.post("/api/events", "{\"title\":\"민수 병원\"," + start + "}");
		assertThat(own.statusCode()).isEqualTo(201);
		HttpResponse<String> all = minsu.post("/api/events", "{\"title\":\"전사 회식\"," + start + ",\"shared\":true}");
		assertThat(all.statusCode()).isEqualTo(201);

		assertThat(minsu.get("/api/events").body()).contains("민수 병원", "전사 회식");
		assertThat(admin.get("/api/events").body()).contains("전사 회식").doesNotContain("민수 병원");
		assertThat(admin.get("/api/alerts").body()).doesNotContain("민수 병원");
		long ownId = json(own).path("id").asLong();
		assertThat(admin.put("/api/events/" + ownId, "{\"title\":\"바꾸기\"," + start + "}").statusCode())
			.isEqualTo(404);
		// 남이 만든 공유 일정을 혼자만의 것으로 돌릴 수는 없다.
		assertThat(admin.put("/api/events/" + json(all).path("id").asLong(),
				"{\"title\":\"전사 회식\"," + start + ",\"shared\":false}").statusCode()).isEqualTo(403);
	}

	@Test
	void 파일은_방의_멤버만_받고_사진이_아니면_내려받기가_된다() throws Exception {
		Browser admin = admin();
		Browser minsu = member(admin, "minsu", "민수");
		Browser jiyoung = member(admin, "jiyoung", "지영");
		long room = json(admin.post("/api/chat/rooms", "{\"memberIds\":[%d]}".formatted(userId(minsu)))).path("id")
			.asLong();

		HttpResponse<String> page = admin.upload(room, "../../evil.html", "<script>alert(1)</script>");
		assertThat(page.statusCode()).isEqualTo(201);
		assertThat(json(page).path("body").asString()).isEqualTo("evil.html");
		assertThat(json(page).path("file").asBoolean()).isTrue();
		String path = "/api/chat/messages/" + json(page).path("id").asLong() + "/file";
		HttpResponse<String> received = minsu.get(path);
		assertThat(received.body()).isEqualTo("<script>alert(1)</script>");
		assertThat(received.headers().firstValue("Content-Type")).hasValue("application/octet-stream");
		assertThat(received.headers().firstValue("Content-Disposition").orElseThrow()).startsWith("attachment");
		assertThat(jiyoung.get(path).statusCode()).isEqualTo(404);
		assertThat(new Browser().get(path).statusCode()).isEqualTo(401);
		assertThat(jiyoung.upload(room, "a.txt", "끼어들기").statusCode()).isEqualTo(404);
		assertThat(admin.upload(room, "empty.txt", "").statusCode()).isEqualTo(400);
	}

	@Test
	void 클라우드_모드로_바꿔도_로컬만_쓴다() throws Exception {
		Browser admin = admin();
		JsonNode model = json(admin.get("/api/settings/model"));
		assertThat(model.path("cloudEnabled").asBoolean()).isFalse();
		assertThat(model.path("mode").asString()).isEqualTo("local");
	}

}
