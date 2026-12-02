# 단계 1 지시

[기준 문서] `docs/agents/COMMON.md`, `BE.md`, `FE.md`, `docs/PRD.md` 3장 F1·6.1·7.3(단계 1), `docs/개발정리서.md` 6.1, `contract/openapi.yaml` 0.2.0, `sample-data/README.md`

[시작 조건] `docs/PROGRESS.md`의 `S1-1`·`S1-2`·`S1-3`이 `[x]`이며 증거가 있다. 계약 0.2.0이 `main`에 병합돼 있다.

[이번 단계] 단계 1: 입력·저장

[해야 할 일] (PRD 7.3 표에서 그대로)
> BE: Document 엔티티, InputAdapter 인터페이스, UploadAdapter(.eml, 카톡 txt, 이미지, PDF, CSV), 업로드·목록·상세 API
> FE: Inbox 화면(업로드 영역 + 문서 목록 + 상태 배지)

[이번 단계의 계약 범위] `POST /api/uploads`, `GET /api/documents`, `GET /api/documents/{id}`, `GET /api/documents/{id}/original`
- 상태 전이, 업로드 규칙(종류·최대 10MB·오류 코드), `fileType`·`receivedAt`·`sender`의 의미는 계약의 설명을 따른다.
- 이 단계에는 분류·요약·추출이 없다. `category`, `summary`, `confidence`, `tasks`, `events`, `entities`는 비어 있고 화면은 비어 있어도 정상으로 보여야 한다.

[이 단계에서 정하는 구현 방침]
- 종류 판정은 확장자로 한다. `.txt`는 카톡 txt로 취급하고, 형식을 읽지 못하면 `FAILED`와 `failureReason`을 남긴다.
- 읽기: .eml은 머리말과 본문(`text/plain` 우선), 카톡 txt는 날짜·발화자·내용 분리(`KakaoTxtParser`), CSV는 UTF-8(BOM 포함)·CP949 모두 시도, PDF는 텍스트 층만, 이미지는 저장만 한다(`rawText`는 null).
- 원본 파일은 저장소 밖 로컬 폴더(`uploads/`는 `.gitignore`에 있다)에 저장하고 DB에는 경로를 둔다.
- 업로드는 접수 즉시 `202`와 `UPLOADED`를 돌려준다. 저장 후 읽기는 비동기로 해도 되고, 단계 1에서는 짧으면 요청 안에서 끝내도 된다. 어느 쪽이든 상태 전이는 계약과 같아야 한다.
- 스키마는 Flyway 마이그레이션으로 만든다.
- InputAdapter는 인터페이스 하나이고 `UploadAdapter`가 구현한다. 이후 어댑터(Gmail)가 같은 인터페이스로 추가된다.
- 테스트 입력은 `sample-data/`의 파일을 쓴다. 파일은 수정하지 않는다.
- 프론트: 업로드 영역(드래그·선택), 문서 목록(제목·종류·상태 배지·시각), 상태가 `UPLOADED`·`PROCESSING`이면 폴링, 빈 상태·로딩·오류·업로드 실패(415·413) 메시지. 먼저 목 서버로 만들고, 같은 단계에서 실제 API로 확인한다. 타입은 `npm run gen:api`로 생성한다.

[완료 조건]
- PRD 7.3: 화면에서 파일을 올리면 DB에 저장되고 목록에 나타난다
- F1-1: 파일 종류별로 업로드 후 목록에 표시됨 (eml, 카톡 txt, 이미지, PDF, CSV 각각)
- F1-3: InputAdapter 인터페이스 하나로 구현
- 지원하지 않는 형식·빈 파일·10MB 초과는 계약의 오류 코드로 거절된다
- 같은 요청에 대한 백엔드 응답이 계약과 일치한다(계약 위반 없음)

[CI 조건] `backend`, `frontend`, `contract` 워크플로가 실제 단계를 실행해 통과해야 한다. frontend 워크플로는 생성 타입이 계약과 어긋나면 실패한다.

[USER에게 받아야 하는 것] 없음. 화면 확인(`S1-7`)과 병합 승인.

[범위 밖] 분류·요약·추출(단계 2), OCR(단계 3), Gmail(해당 단계), 중복 파일 제거, 인증.

[막히면] 계약과 맞지 않는 부분은 구현하지 말고 계약 변경안으로 만들어 `COMMON.md` A1대로 승인을 요청한다.
