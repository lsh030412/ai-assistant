import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import DocumentDetail from './DocumentDetail';

const base = {
  id: 7,
  source: 'upload',
  fileType: 'eml',
  originalFilename: 'm06.eml',
  title: '납기 변경 문의',
  status: 'READY',
  createdAt: '2026-12-02T10:00:00+09:00',
  receivedAt: '2026-11-30T09:12:00+09:00',
  sender: '가나상사 <a@example.com>',
  rawText: '안녕하세요.\n12/2(수)까지 가능 여부를 회신해 주세요.',
  hasOriginal: true,
  tasks: [],
  events: [],
  entities: [],
  warnings: [],
};

const ready = {
  ...base,
  category: '일정/약속',
  confidence: 0.86,
  summary: '납기를 12/21로 바꿔 달라는 요청',
  processedBy: 'cloud',
  tasks: [
    { id: 1, title: '가나상사에 회신', due: '2026-12-02', done: false, origin: 'ai', evidence: '12/2(수)까지 가능 여부를 회신해 주세요.' },
  ],
  events: [
    { id: 2, title: '납품', start: '2026-12-21T00:00:00+09:00', allDay: true, origin: 'ai', evidence: '12/21(월)로 변경' },
  ],
  entities: [
    { id: 3, name: '가나상사', type: 'company', aliases: ['(주)가나상사'], evidence: '가나상사 드림' },
    { id: 4, name: '850원', type: 'amount', value: 850, aliases: [], evidence: '단가 850원' },
  ],
  warnings: [{ field: 'tasks', reason: "할 일 '지어낸 일': 원문에서 근거를 찾지 못해 버렸습니다." }],
};

function renderDetail(id = '7', search = '') {
  render(
    <MemoryRouter initialEntries={[`/documents/${id}${search}`]}>
      <Routes>
        <Route path="/documents/:id" element={<DocumentDetail />} />
        <Route path="/inbox" element={<h1>받은 자료</h1>} />
      </Routes>
    </MemoryRouter>,
  );
}

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

it('분류·확신도·요약, 할 일·일정·거래처와 근거, 확인할 점, 원문을 보여 준다', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json(ready))));
  renderDetail();

  expect(await screen.findByRole('heading', { level: 1, name: '납기 변경 문의' })).toBeTruthy();
  const summary = screen.getByRole('region', { name: '분류와 요약' });
  expect(summary.textContent).toContain('일정/약속');
  expect(summary.textContent).toContain('86%');
  expect(summary.textContent).toContain('납기를 12/21로 바꿔 달라는 요청');
  expect(summary.textContent).not.toContain('확인 필요');

  const tasks = screen.getByRole('region', { name: '할 일' });
  expect(tasks.textContent).toContain('가나상사에 회신');
  expect(tasks.textContent).toContain('2026-12-02');
  expect(tasks.textContent).toContain('근거: “12/2(수)까지 가능 여부를 회신해 주세요.”');

  const events = screen.getByRole('region', { name: '일정' });
  expect(events.textContent).toContain('2026년 12월 21일');
  expect(events.textContent).toContain('종일');
  expect(events.textContent).toContain('근거: “12/21(월)로 변경”');

  const entities = screen.getByRole('region', { name: '거래처와 금액' });
  expect(entities.textContent).toContain('[거래처] 가나상사');
  expect(entities.textContent).toContain('다른 표기: (주)가나상사');
  expect(entities.textContent).toContain('[금액] 850원');

  expect(screen.getByRole('region', { name: '확인할 점' }).textContent).toContain('근거를 찾지 못해');
  expect(screen.getByRole('region', { name: '원문' }).textContent).toContain('12/2(수)까지');
  expect(screen.getByText(/클라우드 모델/)).toBeTruthy();
});

it('확신도가 0.7보다 낮으면 확인 필요를 보여 준다', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json({ ...ready, confidence: 0.55 }))));
  renderDetail();

  const summary = await screen.findByRole('region', { name: '분류와 요약' });
  expect(within(summary).getByText('확인 필요')).toBeTruthy();
});

it('뽑힌 것이 없으면 없다고 알려 준다', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(() => Promise.resolve(Response.json({ ...ready, tasks: [], events: [], entities: [], warnings: [] }))),
  );
  renderDetail();

  expect(await screen.findByText('뽑힌 할 일이 없습니다.')).toBeTruthy();
  expect(screen.getByText('뽑힌 일정이 없습니다.')).toBeTruthy();
  expect(screen.queryByRole('region', { name: '확인할 점' })).toBeNull();
});

it('글자를 읽지 못한 문서는 분류하지 않았다고 알려 준다', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json({ ...base, fileType: 'image', rawText: null }))));
  renderDetail();

  expect(await screen.findByText(/분류하지 않았습니다/)).toBeTruthy();
  expect(screen.queryByRole('region', { name: '원문' })).toBeNull();
});

it('처리 중이면 안내를 보이고 끝날 때까지 다시 불러온다', async () => {
  const responses = [{ ...base, status: 'PROCESSING' }, { ...base, status: 'PROCESSING' }, ready];
  let calls = 0;
  const fetchMock = vi.fn(() => Promise.resolve(Response.json(responses[Math.min(calls++, 2)])));
  vi.stubGlobal('fetch', fetchMock);
  renderDetail();

  expect(await screen.findByText(/처리 중입니다/)).toBeTruthy();
  await waitFor(() => expect(screen.getByRole('region', { name: '분류와 요약' })).toBeTruthy(), { timeout: 5000 });
  expect(fetchMock.mock.calls.length).toBe(3);
}, 10000);

it('실패한 문서는 사유와 다시 처리 버튼을 보여 주고, 누르면 다시 불러온다', async () => {
  let reprocessed = false;
  const fetchMock = vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input));
    if (url.pathname === '/api/documents/7/reprocess') {
      expect(init?.method).toBe('POST');
      reprocessed = true;
      return Promise.resolve(Response.json({ documentId: 7, status: 'UPLOADED' }, { status: 202 }));
    }
    return Promise.resolve(
      Response.json(
        reprocessed
          ? { ...base, status: 'UPLOADED' }
          : { ...base, status: 'FAILED', failureReason: '클라우드 LLM 호출 한도를 넘었습니다(HTTP 429).' },
      ),
    );
  });
  vi.stubGlobal('fetch', fetchMock);
  renderDetail();

  expect((await screen.findByRole('alert')).textContent).toContain('호출 한도를 넘었습니다');
  expect(screen.queryByRole('region', { name: '분류와 요약' })).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: '다시 처리' }));

  expect(await screen.findByText(/처리 중입니다/)).toBeTruthy();
  expect(screen.queryByRole('button', { name: '다시 처리' })).toBeNull();
});

it('다시 처리 요청이 충돌(409)하면 안내하고 화면을 새로 불러온다', async () => {
  const fetchMock = vi.fn((input: RequestInfo | URL) => {
    const url = new URL(String(input));
    if (url.pathname.endsWith('/reprocess')) {
      return Promise.resolve(
        Response.json({ code: 'CONFLICT', message: '실패한 문서만 다시 처리할 수 있습니다.' }, { status: 409 }),
      );
    }
    return Promise.resolve(Response.json({ ...base, status: 'FAILED', failureReason: '사유' }));
  });
  vi.stubGlobal('fetch', fetchMock);
  renderDetail();

  fireEvent.click(await screen.findByRole('button', { name: '다시 처리' }));

  expect(await screen.findByText(/이미 다시 처리되었거나/)).toBeTruthy();
});

it('없는 문서는 찾을 수 없다고 알려 준다', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(() => Promise.resolve(Response.json({ code: 'NOT_FOUND', message: '없음' }, { status: 404 }))),
  );
  renderDetail('999');

  expect((await screen.findByRole('alert')).textContent).toContain('문서를 찾을 수 없습니다');
  expect(screen.getByRole('link', { name: '받은 자료로 돌아가기' })).toBeTruthy();
});

it('서버에 연결하지 못하면 오류를 보여 주고 다시 불러올 수 있다', async () => {
  let calls = 0;
  vi.stubGlobal(
    'fetch',
    vi.fn(() => {
      calls += 1;
      return calls === 1 ? Promise.reject(new TypeError('Failed to fetch')) : Promise.resolve(Response.json(ready));
    }),
  );
  renderDetail();

  expect((await screen.findByRole('alert')).textContent).toContain('Failed to fetch');
  fireEvent.click(screen.getByRole('button', { name: '다시 불러오기' }));
  expect(await screen.findByRole('heading', { level: 1, name: '납기 변경 문의' })).toBeTruthy();
});

it('출처에서 넘어오면 원문에서 근거 문장을 표시한다', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json(ready))));
  renderDetail('7', `?quote=${encodeURIComponent('12/2(수)까지 가능 여부를')}`);

  const raw = await screen.findByRole('region', { name: '원문' });
  expect(raw.querySelector('mark')?.textContent).toBe('12/2(수)까지 가능 여부를');
  expect(raw.querySelector('pre')?.textContent).toBe(ready.rawText);
});
