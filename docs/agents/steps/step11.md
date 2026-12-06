# 단계 11 지시

[기준 문서] `docs/agents/COMMON.md`, `docs/PRD.md` F11, `contract/openapi.yaml` 0.13.0

[시작 조건] 계약 0.13.0 승인·병합, S11-1(Slack 앱·토큰 준비) 완료.

[이번 단계] 단계 11: Slack 입력과 알림

[이번 단계의 계약 범위] `/api/slack/status`, `/api/slack/sync`, `/api/slack/test`, `/api/slack/briefing`, `/api/slack/sent`, `/api/settings/slack`, 문서 source `slack`·fileType `slack_msg`, Alert.slackNotifiedAt

[완료 조건]
- F11-1: 입력 채널의 메시지(스레드 포함)가 문서가 되어 분류·추출됨. 같은 메시지는 한 번만 가져옴. 봇 메시지·입력 채널 밖 메시지는 가져오지 않음. Slack에 아무것도 쓰지 않음
- F11-2: 알림이 새로 ACTIVE가 되면 한 번 보냄(켠 경우만). 보내는 글은 종류·제목·상세뿐. 보낸 기록에 글 전체가 남음. 시험 전송·브리핑 보내기는 사용자가 누를 때만

## 확정한 결정
- 원칙 변경(USER, 2026-12-06): "외부 발송 없음"에 Slack 알림 하나를 예외로 둔다. 메일·초대·다른 채널은 그대로 만들지 않는다.
- 토큰(`SLACK_BOT_TOKEN`, `SLACK_APP_TOKEN`)은 사용자가 `.env`에 직접 넣는다. 채널 id는 `SLACK_INPUT_CHANNELS`, `SLACK_NOTIFY_CHANNEL`.
- 연결 방식은 Socket Mode(공개 주소 불필요).
- Slack 메시지도 민감 판정·마스킹·로그를 지나는 같은 파이프라인을 쓴다.

## 하지 않는 것
- Slack에서 명령 실행, 답글·반응 쓰기, 다른 사람에게 DM, 채널 자동 가입, 알림 채널을 API로 바꾸기.

## 구현 방침
- 보내기는 한 클래스(`SlackNotifier`)만 한다. 테스트로 그 밖에는 Slack 쓰기 호출이 없음을 확인한다.
- 실제 Slack 시험은 USER가 만든 테스트 워크스페이스의 가상 메시지만.
