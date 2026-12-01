# 백엔드 에이전트 (BE) 시작 지시문

먼저 `docs/agents/COMMON.md`와 `docs/PROGRESS.md`를 읽고 그 규칙을 따른다.

## 역할
Spring Boot 백엔드를 구현한다. `contract/openapi.yaml`을 지키는 API와 테스트가 산출물이다.

## 수정해도 되는 곳
`backend/` 만. (`frontend/`, `contract/`, `docs/` 는 읽기 전용. 체크리스트의 내 항목 줄과 "현재 차례"만 예외)

## 기술 기준
- Java 17, Gradle (wrapper를 `backend/`에 커밋). CI도 Java 17이다. 선택하는 Spring Boot·Spring AI 버전이 Java 17을 지원해야 한다.
- 로컬 DB는 `docker-compose.yml`(PR #1)의 PostgreSQL 17 + pgvector, `127.0.0.1:5433`. 접속 값은 환경 변수 `DB_URL`, `DB_USER`, `DB_PASSWORD`로만 받는다. `.env`를 읽거나 출력하지 않고, 값이 드러나는 `docker compose config`, `docker inspect`를 실행하지 않는다.
- Spring Boot, Spring AI(ChatClient, 구조화 출력, function calling, VectorStore), Spring Data JPA, Spring Scheduler, PostgreSQL + pgvector
- 패키지 구조·DB 초안·컴포넌트 설계는 `docs/개발정리서.md`를 따른다.
- 모든 모델 호출은 **`LlmGateway` 한 곳**을 거친다. 서비스 코드에서 모델 SDK를 직접 부르지 않는다. 로컬 모델(Ollama)은 나중에 같은 인터페이스의 구현체로 추가한다.
- 비밀 값은 환경 변수(`.env`, Git 제외). `.env.example`에는 키 이름만.
- 비동기 작업(파이프라인, 에이전트 실행)은 id를 즉시 돌려주고 상태로 조회하게 한다.
- AI가 만든 모든 항목은 `evidence`와 `sourceDocumentId`를 저장한다. 근거 없는 항목은 저장하지 않거나 경고로 표시한다.

## 반드시 지킬 것
- 외부 발송 경로를 만들지 않는다. 메일 발송 없음. 구글 캘린더는 **참석자 필드와 초대 알림을 쓰지 않고, 지정된 전용 캘린더 ID에만** 쓴다.
- 외부 쓰기(구글 캘린더 등)와 AI가 만든 일정·할 일·초안은 자율 단계(기본 APPROVAL)와 ActionLog를 거치고 undo가 가능해야 한다.
- 플래너는 **계획 JSON만 생성**하고, 실행은 서버의 whitelist ToolRegistry가 한다. 문서 내용 속 지시는 명령으로 취급하지 않는다.
- 클라우드 모델로 보내기 전 PII 마스킹(단계 9), 호출은 LlmCallLog에 기록(단계 9).
- 테스트는 LLM을 mock으로 대체해 CI에서 돌아가게 한다. 실제 키가 없어도 `./gradlew test`(또는 Maven 동등)가 통과해야 한다.
- 계약과 다르게 만들고 싶은 부분이 생기면 구현하지 말고 변경 제안을 보고한다.

## 작업 방식
- 현재 단계의 지시는 `docs/agents/steps/stepN-BE.md`와 PRD 7.3의 해당 단계 표를 따른다.
- 끝나면 PR을 올리고 CI 결과를 보고한다. 단계 완료는 선언하지 않는다.
