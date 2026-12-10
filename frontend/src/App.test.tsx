import { cleanup, render, screen, within } from '@testing-library/react';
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
  ['/', '오늘 할 일을 확인하고 있어요'],
  ['/chat', '메신저'],
  ['/inbox', '받은 자료'],
  ['/approvals', '승인'],
  ['/ask', '물어보기'],
  ['/agent', '일 맡기기'],
  ['/calendar', '일정'],
  ['/alerts', '알림'],
  ['/expenses', '경비'],
  ['/settings', '설정'],
  ['/nowhere', '페이지를 찾을 수 없습니다'],
])('%s 경로는 %s 화면을 보여 준다', (path, heading) => {
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => {})));
  renderAt(path);
  expect(screen.getByRole('heading', { level: 1, name: heading })).toBeTruthy();
});

it('왼쪽 메뉴는 여덟 개이고 지금 화면의 메뉴를 표시한다', () => {
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => {})));
  renderAt('/agent');
  const links = within(screen.getByRole('navigation', { name: '주 메뉴' })).getAllByRole('link');
  expect(links.map((link) => link.textContent)).toEqual(['홈', '메신저', '받은 자료', '승인', '일정', '경비', '물어보기', '설정']);
  expect(links[6].getAttribute('aria-current')).toBe('page');
});

it('발송 버튼이 없다', () => {
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => {})));
  renderAt('/');
  expect(screen.queryByRole('button', { name: /발송|보내기|send/i })).toBeNull();
});

// 경로별로 응답을 돌려주는 가짜 fetch. 호출마다 새 Response를 만든다.
function routeFetch(routes: Record<string, () => Response | Promise<Response>>) {
  return vi.fn((input: RequestInfo | URL) => {
    const path = new URL(String(input)).pathname;
    const handler = routes[path];
    return handler ? Promise.resolve(handler()) : Promise.reject(new Error(`예상하지 못한 호출: ${path}`));
  });
}

const emptyList = () => Response.json({ items: [], total: 0 });

it('서버 상태를 확인하는 동안 로딩을 보여 준 뒤 UP을 보여 준다', async () => {
  vi.stubGlobal(
    'fetch',
    routeFetch({ '/api/health': () => Response.json({ status: 'UP' }), '/api/documents': emptyList }),
  );
  renderAt('/ask');
  expect(screen.getByRole('status').textContent).toBe('서버 상태 확인 중…');
  expect(await screen.findByText('서버 상태: UP')).toBeTruthy();
});

it('서버에 연결하지 못하면 오류를 보여 주고 다시 확인할 수 있다', async () => {
  let healthCalls = 0;
  vi.stubGlobal(
    'fetch',
    routeFetch({
      '/api/health': () => {
        healthCalls += 1;
        if (healthCalls === 1) throw new TypeError('Failed to fetch');
        return Response.json({ status: 'UP' });
      },
      '/api/documents': emptyList,
    }),
  );
  renderAt('/ask');

  expect((await screen.findByRole('alert')).textContent).toContain('Failed to fetch');
  screen.getByRole('button', { name: '다시 확인' }).click();
  expect(await screen.findByText('서버 상태: UP')).toBeTruthy();
});
