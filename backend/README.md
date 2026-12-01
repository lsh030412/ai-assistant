# backend

Java 17, Spring Boot 4.2.0, Gradle wrapper.

## 환경 변수

앱은 `.env` 파일을 읽지 않는다. 아래 값을 셸의 환경 변수로 넣어야 한다.

| 이름 | 내용 |
|---|---|
| `DB_URL` | 로컬: `jdbc:postgresql://127.0.0.1:5433/ai_assistant` |
| `DB_USER` | DB 사용자 |
| `DB_PASSWORD` | DB 비밀번호 |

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
