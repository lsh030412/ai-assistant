import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import Approvals from './Approvals';
import Settings from './Settings';

const base = { status: 'PENDING', autonomy: 'APPROVAL', documentId: 9, createdAt: '2026-12-03T10:00:00+09:00' };
const draft = { ...base, id: 1, type: 'draft', title: '견적 요청', bodyOriginal: '확인 후 드리겠습니다.' };
const task = {
  ...base,
  id: 2,
  type: 'task',
  title: '견적서 보내기',
  task: { id: 3, title: '견적서 보내기', due: '2026-12-10', done: false, origin: 'ai' },
  evidence: '12월 10일까지 보내 주세요',
};
const action = {
  id: 7,
  kind: 'DRAFT_APPROVED',
  summary: '답장 초안 승인: 견적 요청',
  at: '2026-12-03T10:00:00+09:00',
  undoable: true,
  autonomy: 'NOTIFY',
};

type Call = { method: string; path: string; body: unknown };

function mockApi(items: unknown[], actions: unknown[] = []) {
  const calls: Call[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
      const path = new URL(String(input)).pathname;
      const method = init?.method ?? 'GET';
      calls.push({ method, path, body: init?.body ? JSON.parse(String(init.body)) : undefined });
      if (path === '/api/approvals') return Promise.resolve(Response.json({ items, total: items.length }));
      if (path === '/api/actions') return Promise.resolve(Response.json({ items: actions, total: actions.length }));
      if (path === '/api/settings/autonomy') {
        return Promise.resolve(Response.json(method === 'PUT' ? { draft: 'AUTO' } : { draft: 'APPROVAL' }));
      }
      return Promise.resolve(Response.json({}));
    }),
  );
  return calls;
}

const renderPage = () =>
  render(
    <MemoryRouter>
      <Approvals />
    </MemoryRouter>,
  );

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

it('초안을 고치면 전후를 비교해 보이고 수정 후 승인으로 보낸다', async () => {
  const calls = mockApi([draft]);
  renderPage();

  const card = await screen.findByRole('article', { name: '답장 초안: 견적 요청' });
  expect(within(card).getByText('대기')).toBeTruthy();
  expect(within(card).getByRole('button', { name: '승인' })).toBeTruthy();
  fireEvent.change(within(card).getByLabelText('답장 본문'), { target: { value: '내일 드리겠습니다.' } });
  expect(within(card).getByLabelText('수정 전후 비교').querySelector('ins')?.textContent).toContain('내일');
  fireEvent.click(within(card).getByRole('button', { name: '수정 후 승인' }));

  await vi.waitFor(() =>
    expect(calls).toContainEqual({ method: 'POST', path: '/api/approvals/1/edit', body: { bodyFinal: '내일 드리겠습니다.' } }),
  );
  expect(screen.queryByRole('button', { name: /발송|보내기|send/i })).toBeNull();
});

it('Gmail 초안은 받는 사람을 확인한 뒤에만 보낸다', async () => {
  const calls = mockApi([{ ...draft, sendTo: 'buyer@example.com', sendReady: true }]);
  renderPage();

  const card = await screen.findByRole('article', { name: '답장 초안: 견적 요청' });
  fireEvent.change(within(card).getByLabelText('답장 본문'), { target: { value: '내일 드리겠습니다.' } });
  fireEvent.click(within(card).getByRole('button', { name: '승인하고 보내기' }));
  expect(within(card).getByRole('group', { name: '보내기 확인' }).textContent).toContain('buyer@example.com');
  expect(calls.some((call) => call.method === 'POST')).toBe(false);
  fireEvent.click(within(card).getByRole('button', { name: '보내기' }));

  await vi.waitFor(() =>
    expect(calls).toContainEqual({
      method: 'POST',
      path: '/api/approvals/1/send',
      body: { to: 'buyer@example.com', bodyFinal: '내일 드리겠습니다.' },
    }),
  );
});

it('보내기 권한이 없으면 보내기 버튼 대신 다시 연결하라고 알린다', async () => {
  mockApi([{ ...draft, sendTo: 'buyer@example.com', sendReady: false }]);
  renderPage();

  const card = await screen.findByRole('article', { name: '답장 초안: 견적 요청' });
  expect(card.textContent).toContain('Gmail을 다시 연결');
  expect(within(card).queryByRole('button', { name: /보내기/ })).toBeNull();
});

it('고치지 않은 할 일은 그대로 승인하고, 거절할 수도 있다', async () => {
  const calls = mockApi([task]);
  renderPage();

  fireEvent.click(await screen.findByRole('tab', { name: '할 일·일정 (1)' }));
  fireEvent.click(screen.getByRole('button', { name: '승인' }));
  await vi.waitFor(() => expect(calls.some((c) => c.path === '/api/approvals/2/approve')).toBe(true));
  fireEvent.click(await screen.findByRole('button', { name: '거절' }));
  await vi.waitFor(() => expect(calls.some((c) => c.path === '/api/approvals/2/reject')).toBe(true));
});

it('실행 이력에서 알림을 보이고 되돌린다', async () => {
  const calls = mockApi([], [action]);
  renderPage();

  expect(await screen.findByText('자동 처리 알림')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: '되돌리기' }));

  await vi.waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.path === '/api/actions/7/undo')).toBe(true));
});

it('자율 단계를 바꾸면 그 항목만 저장하고 주의를 알린다', async () => {
  const calls = mockApi([]);
  render(
    <MemoryRouter>
      <Settings />
    </MemoryRouter>,
  );

  fireEvent.change(await screen.findByLabelText('답장 초안'), { target: { value: 'AUTO' } });

  expect((await screen.findByRole('note')).textContent).toContain('확인하기 전에 처리됩니다');
  expect(calls).toContainEqual({ method: 'PUT', path: '/api/settings/autonomy', body: { draft: 'AUTO' } });
});
