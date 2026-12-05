# backend

Java 17, Spring Boot 4.2.0, Gradle wrapper.

## 환경 변수

앱은 `.env` 파일을 읽지 않는다. 아래 값을 셸의 환경 변수로 넣어야 한다.

| 이름 | 내용 |
|---|---|
| `DB_URL` | 로컬: `jdbc:postgresql://127.0.0.1:5433/ai_assistant` |
| `DB_USER` | DB 사용자 |
| `DB_PASSWORD` | DB 비밀번호 |

기능별로 더 필요한 값(없으면 그 기능만 실패하거나 꺼진다): `CLOUD_LLM_API_KEY`, `CLOUD_LLM_MODEL`, `CLOUD_LLM_FALLBACK_MODELS`(선택), `OLLAMA_BASE_URL`, `LOCAL_LLM_MODEL`, `OCR_API_KEY`, `OCR_INVOKE_URL`, `GMAIL_CLIENT_ID`, `GMAIL_CLIENT_SECRET`, `GCAL_CALENDAR_ID`, `UPLOAD_DIR`. 아래 단계 1 설명은 처음 만든 부분의 메모다. 전체 구조는 `docs/개발정리서.md`.

## 실행 (PowerShell, `backend/`에서)

DB 컨테이너(`docker-compose.yml`)가 떠 있어야 한다. 비밀번호는 화면과 명령 기록에 남지 않게 입력받는다. `Read-Host` 줄은 한 줄씩 실행한다(한꺼번에 붙여 넣으면 다음 명령이 입력값으로 들어갈 수 있다).

```powershell
$env:DB_URL = 'jdbc:postgresql://127.0.0.1:5433/ai_assistant'
$env:DB_USER = Read-Host 'DB_USER'
$secure = Read-Host 'DB_PASSWORD' -AsSecureString
$env:DB_PASSWORD = [System.Net.NetworkCredential]::new('', $secure).Password

.\gradlew.bat test --rerun   # 이 DB에 접속해 테스트한다
.\gradlew.bat bootRun
```

- `--rerun`을 빼면 안 된다. 환경 변수만 바꾼 경우 Gradle은 이전 테스트 결과를 그대로 쓰고, 테스트를 실행하지 않은 채 성공할 수 있다.

- 확인: `http://localhost:18080/api/health` → `{"status":"UP"}`
- CORS는 `http://localhost:5173`(Vite 기본 주소)만 허용한다.
- 시작할 때 Flyway가 `src/main/resources/db/migration`을 적용한다. 첫 마이그레이션은 pgvector 확장을 만든다.
- 끝나면 `Remove-Item Env:DB_PASSWORD`로 지운다.

## 단계 1: 업로드·문서 API

- `POST /api/uploads`(multipart, `file`), `GET /api/documents`, `GET /api/documents/{id}`, `GET /api/documents/{id}/original`. 계약은 `contract/openapi.yaml`.
- 종류는 확장자로 판정한다: `.eml`, `.txt`(카카오톡 내보내기), `.png/.jpg/.jpeg`, `.pdf`, `.csv`. 최대 10MB. 오류: 400 `EMPTY_FILE`, 413 `FILE_TOO_LARGE`, 415 `UNSUPPORTED_TYPE`.
- 접수하면 바로 `202`와 `UPLOADED`를 돌려주고, 읽기는 뒤에서 `PROCESSING` → `READY`/`FAILED`로 진행한다.
- 원본은 `UPLOAD_DIR`(기본 `uploads/`, `.gitignore`에 있음)에 저장하고 DB에는 파일 이름만 둔다. 비밀 값이 아니다.
- 입력은 `InputAdapter` 인터페이스로 받는다. 지금은 `UploadAdapter` 하나다.
- 카톡 txt 읽기(`KakaoTxtParser`)는 PC 내보내기 형식을 흉내 낸 샘플로만 시험했다. 실제 내보내기 파일과 다르면 고친다.
- 테스트는 `../sample-data/`의 파일을 그대로 올린다. `.eml` 30통과 카톡 3개는 모두 `READY`가 된다.
