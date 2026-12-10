# AI 비서

받은 메일·메신저 대화·영수증을 AI가 읽고 분류·요약해 할 일·일정·답장 초안을 만들고, 사람이 승인하는 소규모 사업자·팀용 업무 비서. (자바 프로젝트)

- **메일은 사람이 누를 때만 나간다.** Gmail에서 가져온 메일의 답장을 승인함에서 확인하고 보낸다. 자동 발송과 일정 초대는 없다.
- 개발·시연은 가상 샘플 데이터와 전용 테스트 계정만 쓴다.

## 기능
| 화면 | 하는 일 |
|---|---|
| Inbox | 파일 올리기(.eml, 카톡 txt, 이미지, PDF, CSV), 분류·요약·할 일·일정·답장 초안과 근거 보기 |
| Approvals | 초안·영수증·할 일·일정·분류·구글 쓰기의 승인·수정·거절, 실행 이력과 되돌리기 |
| Ask | 업무 기억에 질문, 출처와 함께 답. 근거가 없으면 "찾지 못했습니다" |
| Agent | 말로 한 명령을 계획으로 보여 주고 승인 후 실행 |
| Calendar | 일정·할 일, 겹침·빈 시간, 구글 테스트 캘린더 연동, .ics |
| Alerts | 마감·미답장·일정 충돌, 미루기, 오늘 브리핑 |
| 말투 | 초안을 고친 데서 배운 규칙 보기·켜기·수정·삭제 |
| 전송 로그 | 모델·OCR 호출마다 간 곳, 용도, 가림 여부 |
| Settings | 자율 단계, 모델 모드(자동·클라우드·로컬), Gmail·캘린더 연결 |

## 구성
- 백엔드: Java 17, Spring Boot 4.2.0 (`backend/`) / 프론트: React 19, Vite (`frontend/`)
- DB: PostgreSQL 17 + pgvector (`docker-compose.yml`)
- 모델: Groq `openai/gpt-oss-120b`(클라우드), Ollama `qwen3:4b`(로컬), `bge-m3`(검색 임베딩), 네이버 CLOVA OCR(영수증)
- 프론트와 백엔드의 접점: `contract/openapi.yaml`

## 실행
준비: JDK 17, Node 24, Docker, Ollama.

1. `.env.example`을 `.env`로 복사해 값을 채운다. `.env`는 커밋하지 않는다.
2. DB: `docker compose up -d`
3. 모델: `ollama pull qwen3:4b`, `ollama pull bge-m3`
4. 백엔드: 환경 변수를 넣고 `backend/`에서 `./gradlew bootRun` (앱은 `.env`를 직접 읽지 않는다. `backend/README.md` 참고)
5. 프론트: `frontend/`에서 `.env.example`을 `.env.local`로 복사하고 `npm ci && npm run dev`
6. http://localhost:5173

키가 없는 기능은 실패하거나 꺼진다(클라우드 모델, OCR, Gmail, 캘린더).

## 스크립트
| 파일 | 용도 |
|---|---|
| `scripts/demo_reset.py` | 시연 전 데이터 초기화(기본은 건수만 보여 줌, `--yes`로 삭제) |
| `scripts/rag_eval.py`, `event_eval.py`, `style_eval.py`, `local_compare.py`, `ocr_eval.py`, `agent_check.py` | 평가. 실제 모델을 부르므로 한도·비용에 주의 |

## 알려진 한계
- 무료 클라우드 모델은 하루 토큰 한도가 있다. 한도를 넘으면 분석·답변이 실패한다.
- AI의 초안·추출은 틀릴 수 있다. 승인 전에 읽어야 한다.
- 이름·주소는 가리지 않는다. 민감 판정은 낱말·번호 규칙이다.
- 경비 목록 화면은 없다(영수증은 승인함과 문서에서 본다).
- 로그인·다중 사용자 없음. 내 컴퓨터에서만 쓰는 것을 전제로 한다.

## 문서
- `docs/프로젝트_설명서.md` — 무엇을 왜 만들었나
- `docs/개발정리서.md` — 어떻게 만들었나
- `docs/PRD.md` — 요구사항과 단계
- `docs/평가결과.md` — 측정값과 한계
- `docs/decisions.md` — 비교와 선택 기록
- `docs/PROGRESS.md` — 진행표, `docs/reviews/` — 단계별 검토
