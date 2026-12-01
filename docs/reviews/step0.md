# 단계 0 검토 (S0-9)

- 검토일: 2026-12-01 / 검토: CTL
- 대상: PR #4 `cac9430` (BE), PR #6 `417fda5` (FE), `main` `74d83ae`, 계약 0.1.2

## 결론
**병합을 막을 문제를 찾지 못했다.** 계약과 일치하고, 두 PR 모두 담당 폴더 밖을 바꾸지 않았으며, CI 3개가 통과했다. 단계 완료는 USER 확인(S0-10) 뒤에 정해진다.

## 1. 계약 일치
| 항목 | 계약 / 지시 | 확인한 것 | 결과 |
|---|---|---|---|
| 헬스체크 | `GET /api/health` → 200 `{status}` | 코드, 테스트, 실행 중인 서버(18080) 호출: 200 `{"status":"UP"}`, `application/json` | 일치 |
| 기본 포트 | `servers` 18080 | `application.yml`, `frontend/.env.example`, 두 README | 일치 |
| CORS | `http://localhost:5173`만 | 실행 중인 서버: 5173 GET·preflight 허용, `https://example.com` preflight 403 | 일치 |
| 오류 응답 | `{ code, message, detail }` | 실행 중인 서버의 없는 경로: 404, 계약 형태. 405·500은 테스트 | 일치 |
| FE 타입 | 계약에서 생성 | `npm run gen:api` 다시 실행: `schema.d.ts` 차이 없음(줄바꿈 제외) | 일치 |
| FE 목 서버 | 계약에서 자동 생성 | Prism, 테스트에서 헬스체크 호출 | 충족 |

## 2. 담당 범위
- PR #4: 22개 파일 모두 `backend/`. PR #6: 18개 파일 모두 `frontend/`.
- 두 PR 모두 `contract/`, `docs/`, `.github/`를 바꾸지 않았다.
- `S0-7`·`S0-8`의 체크리스트 커밋은 `docs/PROGRESS.md`만 바꿨고, 추가·수정한 줄은 자기 항목과 "현재 차례"였다. `S0-7`의 후속 증거는 USER 예외 허용으로 추가됐다.

## 3. 완료 조건 (PRD 7.3 단계 0)
| 조건 | 근거 | 결과 |
|---|---|---|
| 프론트에서 목 서버 호출 성공 | 합친 코드의 테스트(Prism 호출) 통과. 화면 표시는 FE 보고(헤드리스 Chrome) | 충족 |
| 백엔드 헬스체크 성공 | 실행 중인 서버 직접 호출 | 충족 |
| 프론트→백엔드 호출(CORS) | 서버의 CORS 응답은 직접 확인. 브라우저에서의 호출은 FE 보고(S0-8 증거) | 충족 |
| CI 3개 통과 | 아래 5장 | 충족 |

- F-ID 인수 조건: 해당 없음.
- 단계 0 지시의 추가 조건(Java 17·Node 24, wrapper와 lock 파일 커밋, 환경 변수로만 접속 값 받기, 단계 1 이후 기능 없음)도 코드에서 확인했다.
- BE 지시의 "비밀번호 인증 DB 접속": BE가 `c8b73b0`으로 로컬 DB(5433)에서 테스트했고, S0-8 증거에 `cac9430`을 5433에 연결해 실행한 기록이 있다. CTL은 5433에 접속하지 않았다.

## 4. 금지 사항
- 발송 기능: 메일·초대 관련 코드와 의존성을 검색해 나오지 않았다. 화면에 발송 버튼이 없다.
- 키·개인정보: 흔한 키 형식, 이메일·전화번호·주민번호 형식을 검색해 나오지 않았다(lock 파일과 생성 파일 등 제외). 추적되는 `.env` 계열 파일은 `.env.example` 두 개이며, `frontend/.env.example`에는 로컬 주소만 있다.
- LLM 호출 코드는 아직 없다.
- `gradle-wrapper.jar`의 SHA-256은 Gradle 9.9.3 공식 값과 같다.

## 5. CI와 재실행
| 검사 | 커밋 | 결과 | 실행된 것 |
|---|---|---|---|
| backend CI | `cac9430` (PR #4) | 통과 | `compileJava`, `test`, `build` (로그 확인) |
| frontend CI | `417fda5` (PR #6) | 통과 | Install, Lint, Build, Test |
| contract CI | `main` `abd3cc8` | 통과 | 계약 린트. 두 PR은 계약을 바꾸지 않아 PR에서는 실행되지 않는다 |

CTL 재실행: `main`에 두 PR을 로컬에서 합쳤다(충돌 없음, push하지 않음).
- 프론트: `npm ci`, `lint`, `build`, `test` 19개 통과
- 백엔드: 일회용 pgvector 컨테이너에서 `gradlew build --rerun-tasks`, 테스트 13개 통과(실패 0, 오류 0, 건너뜀 0). 컨테이너는 삭제했다
- 실행 중인 서버 호출은 검토 시점에 18080에 떠 있던 `java.exe`를 대상으로 했다. CTL이 띄운 것이 아니어서 어느 커밋의 빌드인지는 확인하지 않았다

## 6. 병합을 막지 않는 참고 사항
| # | 내용 | 담당 / 시점 |
|---|---|---|
| N1 | frontend CI는 `schema.d.ts`가 계약과 같은지 검사하지 않고, `contract/`만 바뀌면 실행되지 않는다. 계약을 확정하는 단계에서 타입이 뒤처질 수 있다. 생성 후 차이 검사와 경로 필터에 `contract/openapi.yaml` 추가를 제안한다 | CTL, S1-2 |
| N2 | CI에서 Gradle wrapper JAR을 검증하지 않고 `distributionSha256Sum`도 없다. 지금 JAR은 공식 값과 같다 | 선택 사항 |
| N3 | `npm audit` 8건(high 7, moderate 1). `npm audit --omit=dev`는 0건. FE는 모두 개발용 `@stoplight/prism-cli`에서 온다고 보고했다 | 지켜보기 |
| N4 | 헬스체크는 DB 상태를 매번 점검하지 않는다. 계약은 `status`만 요구한다 | 필요하면 이후 단계 |
| N5 | PR #4 설명의 "실제 프론트엔드에서의 호출은 미확인"은 이후 S0-8에서 확인됐다 | 조치 없음 |
