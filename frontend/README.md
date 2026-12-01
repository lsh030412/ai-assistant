# 프론트엔드

Node 24, npm. 명령은 `frontend/`에서 실행한다.

## 백엔드 없이 실행 (목 서버)

목 서버는 `contract/openapi.yaml`에서 Prism이 자동 생성한다. 터미널 두 개를 쓴다.

```bash
npm ci
npm run mock       # http://127.0.0.1:4010
npm run dev:mock   # http://localhost:5173
```

## 실제 백엔드에 연결

`.env.example`을 `.env.local`로 복사한 뒤 `npm run dev`를 실행한다. 백엔드 기본 주소는 `http://localhost:18080`(계약의 `servers`)이고, 다르면 `.env.local`의 `VITE_API_BASE`를 고친다.
주소의 기본값은 코드에 없다. 개발 서버 포트(5173)는 CORS 허용 대상이라 고정이다.

## 확인

```bash
npm run lint
npm run build
npm test
```

계약이 바뀌면 `npm run gen:api`로 `src/api/schema.d.ts`를 다시 만든다.
