import { cleanup, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import App from './App';

function renderAt(path: string) {
  render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  );
}

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

it.each([
  ['/', 'Inbox'],
  ['/documents/1', '문서 상세'],
  ['/approvals', 'Approvals'],
  ['/ask', 'Ask'],
  ['/agent', 'Agent'],
  ['/calendar', 'Calendar'],
  ['/alerts', 'Alerts'],
  ['/settings', 'Settings'],
  ['/nowhere', '페이지를 찾을 수 없습니다'],
])('%s 경로는 %s 화면을 보여 준다', (path, heading) => {
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => {})));
  renderAt(path);
  expect(screen.getByRole('heading', { level: 1, name: heading })).toBeTruthy();
});

it('발송 버튼이 없다', () => {
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => {})));
  renderAt('/');
  expect(screen.queryByRole('button', { name: /발송|보내기|send/i })).toBeNull();
});

it('서버 상태를 확인하는 동안 로딩을 보여 준 뒤 UP을 보여 준다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json({ status: 'UP' })));
  renderAt('/');
  expect(screen.getByRole('status').textContent).toBe('서버 상태 확인 중…');
  expect(await screen.findByText('서버 상태: UP')).toBeTruthy();
});

it('서버에 연결하지 못하면 오류를 보여 주고 다시 확인할 수 있다', async () => {
  const fetchMock = vi
    .fn()
    .mockRejectedValueOnce(new TypeError('Failed to fetch'))
    .mockResolvedValue(Response.json({ status: 'UP' }));
  vi.stubGlobal('fetch', fetchMock);
  renderAt('/');

  expect((await screen.findByRole('alert')).textContent).toContain('Failed to fetch');
  screen.getByRole('button', { name: '다시 확인' }).click();
  expect(await screen.findByText('서버 상태: UP')).toBeTruthy();
});
