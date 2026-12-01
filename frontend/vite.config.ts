import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// `npm run mock`이 띄우는 Prism 주소. 실제 백엔드 주소는 코드에 두지 않고 VITE_API_BASE로만 받는다.
const MOCK_API_BASE = 'http://127.0.0.1:4010';

export default defineConfig(({ mode }) => ({
  plugins: [react()],
  // CORS 허용 대상이 이 주소뿐이므로, 포트가 사용 중이면 다른 포트로 넘어가지 않고 실패한다.
  server: { port: 5173, strictPort: true },
  define:
    mode === 'mock'
      ? { 'import.meta.env.VITE_API_BASE': JSON.stringify(MOCK_API_BASE) }
      : undefined,
  test: { environment: 'jsdom' },
}));
