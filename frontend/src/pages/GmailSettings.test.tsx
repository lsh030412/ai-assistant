import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import GmailSettings from './GmailSettings';

const renderAt = (url: string) =>
  render(
    <MemoryRouter initialEntries={[url]}>
      <GmailSettings />
    </MemoryRouter>,
  );

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

it('연결돼 있으면 계정을 보여 주고 동기화 결과를 알린다', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof globalThis.fetch>((input) =>
      Promise.resolve(
        String(input).endsWith('/sync')
          ? Response.json({ fetched: 2, skippedDuplicates: 1 }, { status: 202 })
          : Response.json({ connected: true, account: 'tester@example.com' }),
      ),
    ),
  );
  renderAt('/settings?gmail=connected');

  expect(await screen.findByText(/연결됨: tester@example.com/)).toBeTruthy();
  expect(screen.getByText('Gmail을 연결했습니다.')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: '지금 동기화' }));
  expect(await screen.findByText(/새 메일 2통을 가져왔습니다/)).toBeTruthy();
});

it('연결 전에는 동기화 버튼이 없고 실패를 알린다', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json({ connected: false }))));
  renderAt('/settings?gmail=failed');

  expect(await screen.findByRole('button', { name: 'Gmail 연결' })).toBeTruthy();
  expect(screen.queryByRole('button', { name: '지금 동기화' })).toBeNull();
  expect(screen.getByRole('alert').textContent).toContain('실패');
});
