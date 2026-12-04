import { cleanup, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import Home from './Home';
import { monthExpense, todaysEvents } from './homeSummary';
import { today } from './calendarDates';

const day = today();
const month = day.slice(0, 7);

const approval = (id: number, type: string, status = 'PENDING') => ({
  id,
  type,
  status,
  title: `항목 ${id}`,
  createdAt: `${day}T09:00:00+09:00`,
});

const receipt = (id: number, over: object = {}) => ({ id, status: 'REGISTERED', date: day, total: 1000, ...over });

const event = (id: number, over: object = {}) => ({
  id,
  title: `일정 ${id}`,
  start: `${day}T14:00:00+09:00`,
  allDay: false,
  ...over,
});

const list = (items: unknown[]) => () => Response.json({ items, total: items.length });

const briefing = () =>
  Response.json({
    date: day,
    text: '오늘 브리핑 글이에요.',
    source: 'rule',
    counts: { dueToday: 0, needReply: 0, eventsToday: 0, eventsTomorrow: 0, conflicts: 0 },
    alerts: [],
  });

function renderHome(routes: Record<string, () => Response> = {}) {
  const all: Record<string, () => Response> = {
    '/api/approvals': list([]),
    '/api/receipts': list([]),
    '/api/events': list([]),
    '/api/briefing/today': briefing,
    ...routes,
  };
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL) => Promise.resolve(all[new URL(String(input)).pathname]())),
  );
  render(
    <MemoryRouter>
      <Home />
    </MemoryRouter>,
  );
}

const card = (name: string) => within(screen.getByRole('region', { name }));

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

it('이번 달 경비는 등록된 영수증만 더하고, 날짜나 합계가 없어도 깨지지 않는다', () => {
  const receipts = [
    receipt(1, { date: '2026-12-01', total: 2800 }),
    receipt(2, { date: '2026-12-31', total: undefined }),
    receipt(3, { date: '2026-11-30', total: 9999 }),
    receipt(4, { date: undefined, total: 500 }),
    receipt(5, { date: '2026-12-02', total: 700, status: 'PENDING' }),
    receipt(6, { date: '2026-12-02', total: 700, status: 'REJECTED' }),
  ];
  expect(monthExpense(receipts as never, '2026-12')).toEqual({ total: 2800, count: 2 });
});

it('오늘 일정에는 승인 전이거나 거절한 일정을 넣지 않는다', () => {
  const events = [
    event(1),
    event(2, { approvalStatus: 'PENDING' }),
    event(3, { approvalStatus: 'REJECTED' }),
    event(4, { approvalStatus: 'APPROVED', start: `${day}T09:00:00+09:00` }),
    event(5, { start: '2020-01-01T09:00:00+09:00' }),
  ];
  expect(todaysEvents(events as never, day).map((e) => e.id)).toEqual([4, 1]);
});

it('대기 중인 승인 수, 경비, 오늘 일정, 먼저 할 일을 보여 준다', async () => {
  renderHome({
    '/api/approvals': list([
      ...[1, 2, 3, 4, 5, 6].map((id) => approval(id, id <= 2 ? 'receipt' : 'draft')),
      approval(7, 'draft', 'APPROVED'),
    ]),
    '/api/receipts': list([receipt(1, { date: `${month}-01`, total: 12300 })]),
    '/api/events': list([event(1)]),
  });

  expect(await screen.findByRole('heading', { level: 1, name: '확인할 일이 6건 있어요' })).toBeTruthy();
  expect(card('승인 대기').getByText('6건')).toBeTruthy();
  expect(card('승인 대기').getByText('답장 초안 4 · 영수증 2')).toBeTruthy();
  expect(await card('이번 달 경비').findByText('12,300원')).toBeTruthy();
  expect(await card('오늘 일정').findByText('1건')).toBeTruthy();
  const todo = card('먼저 처리하면 좋아요').getAllByRole('link', { name: /확인/ });
  expect(todo).toHaveLength(5);
  expect(todo[0].getAttribute('href')).toBe('/approvals?tab=receipt');
  expect(await screen.findByText('오늘 브리핑 글이에요.')).toBeTruthy();
});

it('비어 있으면 다음에 할 일을 알려 준다', async () => {
  renderHome();
  expect(await screen.findByRole('heading', { level: 1, name: '지금 확인할 일이 없어요' })).toBeTruthy();
  expect(screen.getByText(/자료를 올리면/)).toBeTruthy();
});

it('한 부분을 못 불러와도 나머지는 보이고, 0으로 속이지 않는다', async () => {
  renderHome({
    '/api/receipts': () => Response.json({ message: '서버 오류' }, { status: 500 }),
    '/api/events': list([event(1)]),
  });

  expect(await card('이번 달 경비').findByText('불러오지 못했어요')).toBeTruthy();
  expect(card('이번 달 경비').queryByText('0원')).toBeNull();
  expect(await card('오늘 일정').findByText('1건')).toBeTruthy();
  expect(screen.getByRole('button', { name: '다시 시도' })).toBeTruthy();
});
