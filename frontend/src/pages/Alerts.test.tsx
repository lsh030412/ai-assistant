import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import Alerts from './Alerts';

const items = {
  ACTIVE: [
    { id: 1, kind: 'DEADLINE', title: '리본 입고 확인', detail: '마감 12/4 (오늘)', priority: 90, status: 'ACTIVE', targetType: 'task', targetId: 4 },
    { id: 2, kind: 'UNANSWERED', title: '견적 문의', detail: '받은 지 3일', priority: 65, status: 'ACTIVE', targetType: 'document', targetId: 7 },
  ],
  SNOOZED: [
    { id: 3, kind: 'EVENT_CONFLICT', title: 'A / B', detail: '', priority: 60, status: 'SNOOZED', snoozedUntil: '2026-12-05T09:00:00+09:00', targetType: 'event', targetId: 1 },
  ],
};

const briefing = {
  date: '2026-12-04',
  text: '오늘은 리본 입고 확인이 급합니다.',
  source: 'llm',
  counts: { dueToday: 1, needReply: 1, eventsToday: 0, eventsTomorrow: 0, conflicts: 0 },
  alerts: [],
};

type Call = { method: string; path: string; body: unknown };

function mockServer() {
  const calls: Call[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof globalThis.fetch>((input, init) => {
      const url = new URL(String(input));
      const method = init?.method ?? 'GET';
      const body = typeof init?.body === 'string' ? (JSON.parse(init.body) as unknown) : null;
      calls.push({ method, path: url.pathname, body });
      if (url.pathname === '/api/alerts') {
        const list = items[(url.searchParams.get('status') ?? 'ACTIVE') as 'ACTIVE' | 'SNOOZED'];
        return Promise.resolve(Response.json({ items: list, total: list.length }));
      }
      if (url.pathname === '/api/briefing/today') return Promise.resolve(Response.json(briefing));
      if (url.pathname === '/api/alerts/scan') return Promise.resolve(Response.json({ created: 2 }));
      return Promise.resolve(Response.json(items.ACTIVE[0]));
    }),
  );
  return calls;
}

const renderAlerts = () =>
  render(
    <MemoryRouter>
      <Alerts />
    </MemoryRouter>,
  );

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

it('브리핑과 알림을 보여 주고 대상으로 갈 수 있다', async () => {
  mockServer();
  renderAlerts();

  expect(await screen.findByText('오늘은 리본 입고 확인이 급합니다.')).toBeTruthy();
  expect(screen.getByText(/문장은 AI가 썼습니다/)).toBeTruthy();
  expect(await screen.findByRole('link', { name: '메일 보기' })).toHaveProperty('pathname', '/documents/7');
  expect(screen.getByText(/에 다시 표시/)).toBeTruthy();
});

it('미루기는 지금보다 뒤의 시각을 보낸다', async () => {
  const calls = mockServer();
  renderAlerts();

  fireEvent.click(await screen.findByRole('button', { name: '리본 입고 확인 1시간 뒤로 미루기' }));

  expect(await screen.findByText('1시간 뒤까지 미뤘습니다.')).toBeTruthy();
  const sent = calls.find((c) => c.path === '/api/alerts/1/snooze')?.body as { until: string };
  expect(new Date(sent.until).getTime()).toBeGreaterThan(Date.now());
});

it('지금 점검을 누르면 점검하고 다시 읽는다', async () => {
  const calls = mockServer();
  renderAlerts();
  await screen.findByText('리본 입고 확인');

  fireEvent.click(screen.getByRole('button', { name: '지금 점검' }));

  expect(await screen.findByText('점검했습니다. 새 알림 2건')).toBeTruthy();
  await waitFor(() => expect(calls.filter((c) => c.path === '/api/briefing/today')).toHaveLength(2));
});
