import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import Inbox from './Inbox';

type Item = {
  id: number;
  source: 'upload' | 'kakao_txt' | 'gmail';
  fileType: 'eml' | 'kakao_txt' | 'image' | 'pdf' | 'csv';
  originalFilename: string;
  title: string;
  status: 'UPLOADED' | 'PROCESSING' | 'READY' | 'FAILED';
  createdAt: string;
};

function item(id: number, overrides: Partial<Item> = {}): Item {
  return {
    id,
    source: 'upload',
    fileType: 'eml',
    originalFilename: `m${id}.eml`,
    title: `문서 ${id}`,
    status: 'READY',
    createdAt: '2026-12-02T01:00:00Z',
    ...overrides,
  };
}

const page = (items: Item[], total = items.length) => Response.json({ items, total });

function renderInbox() {
  render(
    <MemoryRouter>
      <Inbox />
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

it('문서가 없으면 빈 상태를 보여 준다', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(page([]))));
  renderInbox();

  expect(screen.getByRole('status').textContent).toBe('문서를 불러오는 중…');
  expect(await screen.findByText(/아직 올린 문서가 없습니다/)).toBeTruthy();
});

it('문서 목록에 제목, 종류, 상태 배지, 시각을 보여 준다', async () => {
  const items = [
    item(4, { title: '견적 문의', status: 'READY' }),
    item(3, { title: 'k01.txt', fileType: 'kakao_txt', source: 'kakao_txt', status: 'FAILED' }),
    item(2, { title: 'a.png', fileType: 'image', status: 'READY' }),
  ];
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(page(items))));
  renderInbox();

  const rows = await screen.findAllByRole('row');
  expect(rows).toHaveLength(4); // 머리글 + 3
  const first = within(rows[1]);
  expect(first.getByRole('link', { name: '견적 문의' }).getAttribute('href')).toBe('/documents/4');
  expect(first.getByText('메일')).toBeTruthy();
  expect(first.getByText('완료')).toBeTruthy();
  expect(within(rows[2]).getByText('카카오톡')).toBeTruthy();
  expect(within(rows[2]).getByText('실패')).toBeTruthy();
  expect(within(rows[3]).getByText('이미지')).toBeTruthy();
});

it('전체가 더 많으면 일부만 보여 준다고 알려 준다', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(page([item(1)], 120))));
  renderInbox();

  expect(await screen.findByText(/전체 120건 중 최근 1건/)).toBeTruthy();
});

it('목록을 불러오지 못하면 오류를 보여 주고 다시 불러올 수 있다', async () => {
  const fetchMock = vi
    .fn()
    .mockRejectedValueOnce(new TypeError('Failed to fetch'))
    .mockImplementation(() => Promise.resolve(page([item(1, { title: '복구됨' })])));
  vi.stubGlobal('fetch', fetchMock);
  renderInbox();

  expect((await screen.findByRole('alert')).textContent).toContain('Failed to fetch');
  fireEvent.click(screen.getByRole('button', { name: '다시 불러오기' }));
  expect(await screen.findByRole('link', { name: '복구됨' })).toBeTruthy();
});

it('처리 중인 문서가 있으면 끝날 때까지 다시 불러온다', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  const responses = [
    page([item(1, { status: 'UPLOADED' })]),
    page([item(1, { status: 'PROCESSING' })]),
    page([item(1, { status: 'READY' })]),
  ];
  const fetchMock = vi.fn(() => Promise.resolve(responses.shift() ?? page([item(1)])));
  vi.stubGlobal('fetch', fetchMock);
  renderInbox();

  expect(await screen.findByText('접수됨')).toBeTruthy();
  await vi.advanceTimersByTimeAsync(1600);
  expect(await screen.findByText('처리 중')).toBeTruthy();
  await vi.advanceTimersByTimeAsync(1600);
  expect(await screen.findByText('완료')).toBeTruthy();

  const calls = fetchMock.mock.calls.length;
  await vi.advanceTimersByTimeAsync(10_000);
  expect(fetchMock.mock.calls.length).toBe(calls); // 끝난 뒤에는 더 부르지 않는다
});

function pick(file: File) {
  fireEvent.change(screen.getByLabelText('파일 선택'), { target: { files: [file] } });
}

it('파일을 고르면 계약의 업로드 경로로 올리고 목록을 다시 불러온다', async () => {
  const calls: { url: string; method: string; body: unknown }[] = [];
  let uploaded = false;
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, method: init?.method ?? 'GET', body: init?.body });
      if (url.endsWith('/api/uploads')) {
        uploaded = true;
        return Promise.resolve(Response.json({ documentId: 9, status: 'UPLOADED' }, { status: 202 }));
      }
      return Promise.resolve(page(uploaded ? [item(9, { title: 'm9.eml', status: 'READY' })] : []));
    }),
  );
  renderInbox();
  await screen.findByText(/아직 올린 문서가 없습니다/);

  pick(new File(['hello'], 'm9.eml', { type: 'message/rfc822' }));

  expect(await screen.findByRole('link', { name: 'm9.eml' })).toBeTruthy();
  const post = calls.find((c) => c.method === 'POST');
  expect(post?.url).toBe('http://api.test/api/uploads');
  expect(post?.body).toBeInstanceOf(FormData);
  expect(((post?.body as FormData).get('file') as File).name).toBe('m9.eml');
});

it.each([
  [415, { code: 'UNSUPPORTED_TYPE', message: 'x' }, /지원하지 않는 형식/],
  [413, { code: 'FILE_TOO_LARGE', message: 'x' }, /최대 10MB/],
  [400, { code: 'EMPTY_FILE', message: 'x' }, /빈 파일/],
])('업로드가 %i로 거절되면 이유를 보여 주고 목록은 그대로다', async (status, body, message) => {
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL) =>
      Promise.resolve(String(input).endsWith('/api/uploads') ? Response.json(body, { status }) : page([item(1)])),
    ),
  );
  renderInbox();
  await screen.findByRole('link', { name: '문서 1' });

  pick(new File(['x'], 'bad.exe'));

  const alert = await screen.findByRole('alert');
  expect(alert.textContent).toContain('bad.exe');
  expect(alert.textContent).toMatch(message);
  expect(screen.getByRole('link', { name: '문서 1' })).toBeTruthy();
});

it('끌어다 놓은 파일도 올린다', async () => {
  const fetchMock = vi.fn((input: RequestInfo | URL) =>
    Promise.resolve(
      String(input).endsWith('/api/uploads')
        ? Response.json({ documentId: 1, status: 'UPLOADED' }, { status: 202 })
        : page([]),
    ),
  );
  vi.stubGlobal('fetch', fetchMock);
  renderInbox();
  await screen.findByText(/아직 올린 문서가 없습니다/);

  const zone = screen.getByText(/끌어다 놓으세요/).closest('div') as HTMLElement;
  fireEvent.drop(zone, { dataTransfer: { files: [new File(['a'], 'a.csv'), new File(['b'], 'b.csv')] } });

  await waitFor(() => {
    const posts = fetchMock.mock.calls.filter(([url]) => String(url).endsWith('/api/uploads'));
    expect(posts).toHaveLength(2);
  });
});

it('발송 버튼이 없다', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(page([]))));
  renderInbox();
  await screen.findByText(/아직 올린 문서가 없습니다/);

  expect(screen.queryByRole('button', { name: /발송|보내기|send/i })).toBeNull();
});

it('분류를 보여 주고, 확신도가 낮으면 확인 필요를 붙인다', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(() =>
      Promise.resolve(
        Response.json({
          items: [
            { ...item(1), category: '견적/주문', confidence: 0.9 },
            { ...item(2), category: '기타', confidence: 0.4 },
            item(3, { status: 'FAILED' }),
          ],
          total: 3,
        }),
      ),
    ),
  );
  renderInbox();

  const rows = await screen.findAllByRole('row');
  expect(within(rows[1]).getByText(/견적\/주문/)).toBeTruthy();
  expect(within(rows[1]).queryByText('확인 필요')).toBeNull();
  expect(within(rows[2]).getByText('확인 필요')).toBeTruthy();
  expect(within(rows[3]).queryByText('확인 필요')).toBeNull();
});
