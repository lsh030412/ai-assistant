import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import Logs from './Logs';
import ModelModeSettings from './ModelModeSettings';

const logs = {
  items: [
    { id: 2, at: '2026-12-04T10:00:00+09:00', model: 'cloud', modelName: 'cloud-model', purpose: 'understanding', masked: true, maskedCount: 2, success: true },
    { id: 1, at: '2026-12-04T09:00:00+09:00', model: 'local', modelName: 'local-model', purpose: 'ask', masked: false, maskedCount: 0, success: false },
  ],
  total: 2,
};

type Call = { method: string; body: unknown };

function mockServer() {
  const calls: Call[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof globalThis.fetch>((input, init) => {
      const path = new URL(String(input)).pathname;
      const method = init?.method ?? 'GET';
      const body = typeof init?.body === 'string' ? (JSON.parse(init.body) as { mode: string }) : null;
      calls.push({ method, body });
      if (path === '/api/llm-logs') return Promise.resolve(Response.json(logs));
      return Promise.resolve(
        Response.json({ mode: body?.mode ?? 'auto', localModel: 'local-model', localAvailable: false }),
      );
    }),
  );
  return calls;
}

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

it('모드를 바꾸고, 로컬이 안 되면 알려 준다', async () => {
  const calls = mockServer();
  render(
    <MemoryRouter>
      <ModelModeSettings />
    </MemoryRouter>,
  );

  expect(await screen.findByText(/연결 안 됨/)).toBeTruthy();
  expect(screen.getByText(/클라우드로 대신 보내지 않습니다/)).toBeTruthy();
  fireEvent.click(screen.getByRole('radio', { name: /^로컬/ }));

  await waitFor(() => expect(calls.find((c) => c.method === 'PUT')?.body).toEqual({ mode: 'local' }));
  expect(await screen.findByText('저장했습니다. 다음 호출부터 적용됩니다.')).toBeTruthy();
});

it('전송 로그에 간 곳, 용도, 가림, 결과가 보인다', async () => {
  mockServer();
  render(<Logs />);

  expect(await screen.findByText('문서 이해')).toBeTruthy();
  expect(screen.getByText('2개')).toBeTruthy();
  expect(screen.getByText('이 컴퓨터')).toBeTruthy();
  expect(screen.getByText('실패')).toBeTruthy();
});
