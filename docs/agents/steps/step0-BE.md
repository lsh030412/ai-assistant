# 단계 0 지시 — BE

[역할] 백엔드 에이전트. 담당 범위(`backend/`) 밖 파일은 수정하지 않는다. 체크리스트의 내 항목 줄과 "현재 차례"만 예외.

[기준 문서] `docs/agents/COMMON.md`, `docs/agents/BE.md`, `docs/PRD.md` 5장·6.1·7.3(단계 0), `contract/openapi.yaml` 0.1.2

[시작 조건] `docs/PROGRESS.md`의 현재 차례가 `S0-7` / BE이고, 앞 항목(`S0-6`)이 `[x]`이며 증거가 있다.

[이번 단계] 단계 0: 계약과 골격

[해야 할 일] (PRD 7.3 표에서 그대로)
> Spring Boot 프로젝트, PostgreSQL+pgvector 연결, 헬스체크, 환경 변수 구조

체크리스트 `S0-7`: Spring Boot 골격, DB 연결, 헬스체크 API, 환경 변수 구조, backend CI 통과

[이번 단계의 계약 범위] `GET /api/health` → `200`, `{ "status": "UP" }`
- 공통 규칙(PRD 6.1): JSON, UTF-8, 날짜는 ISO-8601, 오류 응답은 `{ code, message, detail }`
- Spring Actuator의 기본 경로(`/actuator/health`)는 계약 경로가 아니다.

[환경]
- Java 17, Gradle. `backend/gradlew`와 wrapper 파일을 커밋한다.
- DB: 루트 `docker-compose.yml`(PR #1)의 PostgreSQL 17 + pgvector, `127.0.0.1:5433`, DB 이름 `ai_assistant`. 이 파일이 `main`에 없으면 시작하지 말고 보고한다.
- 환경 변수 이름은 `.env.example` 기준(`DB_URL`, `DB_USER`, `DB_PASSWORD`). 로컬 `DB_URL` 형식: `jdbc:postgresql://127.0.0.1:5433/ai_assistant`
- 비밀 값은 USER가 직접 입력한다. `.env`를 읽거나 출력하지 않고, `docker compose config`, `docker inspect`를 실행하지 않는다. USER의 입력이 필요하면 방법만 안내한다.
- 서버 기본 포트는 `18080`(계약의 `servers`). 개발 노트북의 8080은 Oracle 리스너가 사용하며, Oracle은 그대로 둔다. CORS는 React 개발 서버 주소(Vite 기본값 `http://localhost:5173`)만 허용한다.

[완료 조건]
- PRD 7.3 중 BE 몫: 백엔드 헬스체크 성공, 프론트→백엔드 호출(CORS) 허용
- 비밀번호 인증을 거치는 앱의 DB 접속을 확인한다. 아직 확인된 적이 없다. pgvector 확장을 앱이 접속한 DB에서 쓸 수 있는지도 확인한다.
- F-ID 인수 조건: 해당 없음

[CI 조건] `backend` 워크플로가 통과해야 한다. CI가 깨지면 미완료다.
- CI는 `backend/`에서 `bash ./gradlew build --no-daemon`을 실행한다.
- CI 환경: Java 17, `pgvector/pgvector:pg17` 서비스 컨테이너, `DB_URL`·`DB_USER`·`DB_PASSWORD`는 워크플로가 일회용 값으로 넣는다.
- LLM은 mock으로 대체한다. 테스트는 실제 키나 모델 서버 없이 통과해야 한다.

[금지] 계약 임의 변경, 발송 기능 추가, 실제 개인정보 사용, 비밀 키를 코드에 직접 기록. 단계 1 이후의 기능(Document 엔티티, 업로드 API 등)은 만들지 않는다.

[막히면] 계약과 맞지 않는 부분을 목록으로 보고하고 멈춘다 (임의로 우회하지 않는다). CI 워크플로 자체의 문제는 고치지 말고 CTL에게 보고한다.

[보고] PR 설명은 `COMMON.md` 9번 형식. "PR을 올렸고 CI 결과는 ○○"까지만 보고한다.
