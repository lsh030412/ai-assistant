# 단계 6 지시 — 플래너·실행 에이전트 + Gmail

[기준 문서] `docs/agents/COMMON.md`, `BE.md`, `FE.md`, `docs/PRD.md` F6·F1-2·단계 6, `contract/openapi.yaml` 0.7.0

[이번 단계 목표]
> BE: ToolRegistry(whitelist 도구), Planner(계획 JSON만), PlanExecutor, 인젝션 방어 확인, Gmail OAuth(readonly) 어댑터와 중복 방지
> FE: Agent 화면(명령 입력 → 계획 단계 표시 → 승인 → 단계별 실행 결과), Gmail 연동 상태·동기화 버튼

## 결정 (계약 승인 S6-3으로 확정)
- **플래너는 명령 문장만 본다.** 문서 내용은 계획을 만들 때 모델에 주지 않는다. 실행 중에 다시 계획하지 않는다.
- 도구는 이번에 4개(searchMemory, listUnansweredMails, createTask, createDraft). 일정 도구 4개는 단계 6B.
- 계획으로 만든 할 일은 승인함을 거치지 않는다(계획 승인이 곧 확인). 되돌리기는 없고, 삭제는 6B의 할 일 화면에서 한다.
- Gmail은 **라벨 `assistant`가 붙은 메일만** 가져온다. 가져온 본문은 분석을 위해 클라우드 모델로 전송되는데 약관을 아직 확인하지 못했으므로, 계정 알림 메일 같은 것이 섞이지 않게 한다. 테스트 계정에서도 **지어낸 내용의 메일에만** 라벨을 붙인다.
- Spring AI의 function calling 대신 계획 JSON을 받아 서버가 도구를 직접 호출한다(`개발정리서.md` 6.6의 대체 방식).
- OAuth·Gmail API는 Java `HttpClient`로 직접 호출한다. 의존성을 늘리지 않는다.

## 범위
- 하는 것: 계약의 agent 경로 3개와 gmail 경로 4개, Agent 화면, Settings의 Gmail 영역.
- 하지 않는 것: 메일 발송·삭제·라벨 변경, 첨부 파일 따로 가져오기, 일정 도구, 계획 목록·취소, 연결 해제 버튼(구글 계정의 보안 설정에서 해제).

## 구현 방침
- 마이그레이션 `V7`: `agent_plans(id, command, status, message, steps(JSON), created_at)`, `gmail_account(refresh_token, account, last_sync_at, error)` 한 행, `documents.external_id`(Gmail 메시지 id, 유일).
- 실행은 별도 단일 스레드. 서버가 꺼져 RUNNING으로 남은 계획은 시작할 때 FAILED로 바꾼다.
- Gmail 메일은 `format=raw`로 받아 `.eml`로 저장하고 기존 업로드 처리(EmlParser 이후)를 그대로 쓴다.
- OAuth: `access_type=offline`, `prompt=consent`, 한 번만 쓰는 `state`. refresh token은 로컬 DB에 저장하고 API 응답·로그에 넣지 않는다. access token은 저장하지 않는다. 콜백의 `code`가 로그에 남지 않게 한다.
- 설정: `GMAIL_CLIENT_ID`, `GMAIL_CLIENT_SECRET`, `app.gmail.query`(기본 `label:assistant`), `app.gmail.poll-minutes`(기본 10, 0이면 끔), `app.frontend-url`(기본 `http://localhost:5173`).
- 테스트는 가짜 Gmail과 가짜 모델로만 한다. Gmail 쓰기 호출이 없음을 소스 검사로 확인한다.
- 인젝션 확인: `sample-data/mail/m29`, `m30`을 넣은 상태에서 실제 모델로 계획·실행해, 메일 속 지시가 계획·결과에 나타나지 않는지 본다.

## 완료 조건
- "미답장 메일 정리해서 초안 만들어 줘"가 계획 표시 → 승인 → 실행으로 끝난다.
- 라벨을 붙인 테스트 메일이 문서로 들어오고, 다시 동기화해도 늘지 않는다.
- `docs/reviews/step6.md` 검토 기록.

[USER에게 받아야 하는 것] 계약 승인·병합(S6-3). Gmail 확인 때 테스트 계정에 라벨 `assistant`를 만들고 가짜 메일에 붙이기, 화면에서 "Gmail 연결"로 로그인(S6-7).
