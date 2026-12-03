import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import Agent from './Agent';

const planned = {
  id: 7,
  command: '미답장 메일 정리해서 초안 만들어 줘',
  status: 'PLANNED',
  steps: [
    { no: 1, tool: 'listUnansweredMails', args: {}, status: 'PENDING' },
    { no: 2, tool: 'createDraft', args: { fromStep: 1 }, status: 'PENDING' },
  ],
};

const done = {
  ...planned,
  status: 'DONE',
  steps: [
    { ...planned.steps[0], status: 'DONE', result: { summary: '답장이 필요한 메일 1통', documents: [{ id: 3, title: '견적 문의' }] } },
    {
      ...planned.steps[1],
      status: 'DONE',
      result: { summary: '새 초안 1건', documents: [{ id: 3, title: '견적 문의', note: '초안을 만듦' }] },
    },
  ],
};

const renderAgent = () =>
  render(
    <MemoryRouter>
      <Agent />
    </MemoryRouter>,
  );

function command(value: string) {
  fireEvent.change(screen.getByLabelText('명령'), { target: { value } });
  fireEvent.click(screen.getByRole('button', { name: '계획 만들기' }));
}

function mockFetch(handler: (path: string) => Response) {
  const fetch = vi.fn<typeof globalThis.fetch>((input) => Promise.resolve(handler(new URL(String(input)).pathname)));
  vi.stubGlobal('fetch', fetch);
  return fetch;
}

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  sessionStorage.clear();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

it('계획을 보여 주고 승인해야 실행하며 끝날 때까지 다시 읽는다', async () => {
  const fetch = mockFetch((path) => {
    if (path.endsWith('/execute')) return Response.json({ ...planned, status: 'RUNNING' }, { status: 202 });
    return Response.json(path === '/api/agent/plans' ? planned : done);
  });
  renderAgent();
  command('미답장 메일 정리해서 초안 만들어 줘');

  expect(await screen.findByText('대상: 1단계의 문서')).toBeTruthy();
  expect(fetch).toHaveBeenCalledTimes(1);
  fireEvent.click(screen.getByRole('button', { name: '승인하고 실행' }));

  expect(await screen.findByText('새 초안 1건', {}, { timeout: 4000 })).toBeTruthy();
  expect(screen.getByRole('link', { name: '승인함에서 초안 확인' }).getAttribute('href')).toBe('/approvals');
  expect(screen.queryByRole('button', { name: '승인하고 실행' })).toBeNull();
});

it('할 수 없는 요청은 이유를 보여 주고 승인 버튼이 없다', async () => {
  mockFetch(() => Response.json({ id: 8, command: '메일 보내 줘', status: 'PLANNED', message: '발송은 할 수 없습니다.', steps: [] }));
  renderAgent();
  command('메일 보내 줘');

  expect(await screen.findByText('발송은 할 수 없습니다.')).toBeTruthy();
  expect(screen.queryByRole('button', { name: '승인하고 실행' })).toBeNull();
});
