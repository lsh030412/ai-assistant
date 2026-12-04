import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import ApprovalCard from './ApprovalCard';
import Calendar from './Calendar';
import { monthGrid, today } from './calendarDates';

const day = today();

const aiEvent = {
  id: 1,
  title: '거래처 미팅',
  start: `${day}T14:00:00+09:00`,
  origin: 'ai',
  evidence: '14시에 미팅합시다.',
  sourceDocumentId: 3,
  syncState: 'LOCAL_ONLY',
  conflicts: [2],
};

const googleEvent = {
  id: 2,
  title: '구글 회의',
  start: `${day}T14:30:00+09:00`,
  origin: 'google',
  syncState: 'IMPORTED',
  conflicts: [1],
};

const task = { id: 5, title: '견적 보내기', done: false, origin: 'manual', due: day };

type Call = { method: string; path: string; body: unknown };

function mockServer() {
  const calls: Call[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof globalThis.fetch>((input, init) => {
      const path = new URL(String(input)).pathname;
      const method = init?.method ?? 'GET';
      const body = typeof init?.body === 'string' ? (JSON.parse(init.body) as unknown) : null;
      calls.push({ method, path, body });
      if (method === 'DELETE') return Promise.resolve(new Response(null, { status: 204 }));
      if (path === '/api/events' && method === 'GET')
        return Promise.resolve(Response.json({ items: [aiEvent, googleEvent], total: 2 }));
      if (path === '/api/tasks' && method === 'GET') return Promise.resolve(Response.json({ items: [task], total: 1 }));
      if (path.endsWith('/status')) return Promise.resolve(Response.json({ connected: true }));
      if (path.endsWith('/sync')) return Promise.resolve(Response.json({ imported: 1, exportedOrPending: 2, removed: 0 }));
      return Promise.resolve(Response.json({ ...aiEvent, id: 9, conflicts: [1] }, { status: 201 }));
    }),
  );
  return calls;
}

const renderCalendar = () =>
  render(
    <MemoryRouter>
      <Calendar />
    </MemoryRouter>,
  );

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

it('달력의 날짜는 일요일부터 그 달을 모두 덮는다', () => {
  const weeks = monthGrid('2026-12');
  expect(weeks[0][0]).toBe('2026-11-29');
  expect(weeks.at(-1)?.[6]).toBe('2027-01-02');
});

it('AI 일정은 배지·근거·겹침을 보여 주고 구글 일정은 고칠 수 없다', async () => {
  mockServer();
  renderCalendar();

  fireEvent.click(await screen.findByRole('button', { name: /14:00 거래처 미팅/ }));
  expect(screen.getByText('근거: “14시에 미팅합시다.”')).toBeTruthy();
  expect(screen.getByRole('link', { name: '원문 문서 보기' }).getAttribute('href')).toBe('/documents/3');
  expect(screen.getByText(/시간이 겹칩니다: 구글 회의/)).toBeTruthy();
  expect(screen.getByRole('button', { name: '저장' })).toBeTruthy();

  fireEvent.click(screen.getByRole('button', { name: /14:30 구글 회의/ }));
  expect(screen.getByText(/구글 캘린더에서 고쳐 주세요/)).toBeTruthy();
  expect(screen.queryByRole('button', { name: '저장' })).toBeNull();
  expect(screen.queryByRole('button', { name: '삭제' })).toBeNull();
});

it('날짜를 눌러 일정을 추가하고 겹침을 알린다', async () => {
  const calls = mockServer();
  renderCalendar();

  fireEvent.click(await screen.findByRole('button', { name: `${day}에 일정 추가` }));
  fireEvent.change(screen.getByLabelText('제목'), { target: { value: '새 회의' } });
  fireEvent.click(screen.getByRole('button', { name: '저장' }));

  expect(await screen.findByText(/겹치는 일정이 1건/)).toBeTruthy();
  const sent = calls.find((c) => c.method === 'POST' && c.path === '/api/events');
  expect(sent?.body).toEqual({ title: '새 회의', start: `${day}T09:00:00+09:00`, allDay: false });
});

it('삭제는 한 번 더 눌러야 하고, 할 일은 완료 표시를 보낸다', async () => {
  const calls = mockServer();
  renderCalendar();

  fireEvent.click(await screen.findByRole('button', { name: /14:00 거래처 미팅/ }));
  fireEvent.click(screen.getByRole('button', { name: '삭제' }));
  expect(calls.some((c) => c.method === 'DELETE')).toBe(false);
  fireEvent.click(screen.getByRole('button', { name: '정말 삭제' }));
  await waitFor(() => expect(calls.some((c) => c.method === 'DELETE' && c.path === '/api/events/1')).toBe(true));

  fireEvent.click(await screen.findByRole('checkbox', { name: '견적 보내기' }));
  await waitFor(() =>
    expect(calls.find((c) => c.method === 'PUT' && c.path === '/api/tasks/5')?.body).toEqual({
      title: '견적 보내기',
      due: day,
      done: true,
    }),
  );
});

it('구글에 못 올라간 저장은 알리고 그 자리에서 다시 시도한다', async () => {
  const calls = mockServer();
  renderCalendar();

  fireEvent.click(await screen.findByRole('button', { name: `${day}에 일정 추가` }));
  expect(screen.queryByText(/구글 캘린더에는 올리지 못했습니다/)).toBeNull();
  fireEvent.change(screen.getByLabelText('제목'), { target: { value: '새 회의' } });
  fireEvent.click(screen.getByRole('button', { name: '저장' }));

  await screen.findByText(/구글에서 바뀐 것을 반영했습니다/);
  const before = syncs(calls);
  fireEvent.click(await screen.findByRole('button', { name: '다시 시도' }));

  expect(await screen.findByText(/동기화했습니다. 구글에 보낸 것 2건/)).toBeTruthy();
  expect(syncs(calls)).toBe(before + 1);
});

const syncs = (calls: Call[]) => calls.filter((c) => c.path === '/api/calendar/google/sync').length;

it('화면을 열 때와 창으로 돌아올 때 스스로 동기화하고, 바뀐 것이 있으면 일정을 다시 읽는다', async () => {
  const calls = mockServer();
  renderCalendar();

  expect(await screen.findByText(/구글에서 바뀐 것을 반영했습니다 \(가져옴 1건, 지워짐 0건\)/)).toBeTruthy();
  await waitFor(() => expect(calls.filter((c) => c.method === 'GET' && c.path === '/api/events')).toHaveLength(2));
  expect(syncs(calls)).toBe(1);

  fireEvent.focus(window);

  await waitFor(() => expect(syncs(calls)).toBe(2));
});

it('달력 위의 버튼으로도 동기화한다', async () => {
  const calls = mockServer();
  renderCalendar();
  await screen.findByText(/구글에서 바뀐 것을 반영했습니다/);

  fireEvent.click(screen.getByRole('button', { name: '구글 동기화' }));

  expect(await screen.findByText(/가져옴 1건, 구글에서 지워짐 0건/)).toBeTruthy();
  expect(syncs(calls)).toBe(2);
});

it('동기화 결과를 알린다', async () => {
  mockServer();
  renderCalendar();

  fireEvent.click(await screen.findByRole('button', { name: '캘린더 동기화' }));

  expect(await screen.findByText(/가져옴 1건, 구글에서 지워짐 0건, 구글에 쓸 것 2건/)).toBeTruthy();
});

it('구글 쓰기 승인 항목은 무엇을 쓸지 보여 주고 승인만 보낸다', async () => {
  const calls = mockServer();
  render(
    <MemoryRouter>
      <ApprovalCard
        item={{
          id: 8,
          type: 'calendar',
          status: 'PENDING',
          title: '거래처 미팅',
          createdAt: `${day}T09:00:00+09:00`,
          calendarOp: 'DELETE',
          event: { id: 1, title: '거래처 미팅', start: `${day}T14:00:00+09:00`, origin: 'manual', allDay: false },
        }}
        onDone={() => {}}
      />
    </MemoryRouter>,
  );

  expect(screen.getByText('구글 일정 삭제')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: '승인' }));
  await waitFor(() => expect(calls.some((c) => c.path === '/api/approvals/8/approve')).toBe(true));
});
