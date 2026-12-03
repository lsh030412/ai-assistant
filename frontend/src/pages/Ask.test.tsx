import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import Ask from './Ask';

const found = {
  found: true,
  answer: '개당 850원입니다.',
  processedBy: 'cloud',
  citations: [{ documentId: 4, chunkId: 1, title: '단가 회신', snippet: '개당 850원으로 합의합니다.' }],
};

function mockAsk(response: () => Response) {
  const fetch = vi.fn<typeof globalThis.fetch>(() => Promise.resolve(response()));
  vi.stubGlobal('fetch', fetch);
  return fetch;
}

const renderAsk = () =>
  render(
    <MemoryRouter>
      <Ask />
    </MemoryRouter>,
  );

function ask(question: string) {
  fireEvent.change(screen.getByLabelText('질문'), { target: { value: question } });
  fireEvent.click(screen.getByRole('button', { name: '묻기' }));
}

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  sessionStorage.clear();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

it('답과 출처를 보여 주고 출처는 근거 문장과 함께 원문으로 연결한다', async () => {
  const fetch = mockAsk(() => Response.json(found));
  renderAsk();
  ask('  단가 얼마였지?  ');

  expect(await screen.findByText('개당 850원입니다.')).toBeTruthy();
  const link = screen.getByRole('link', { name: '단가 회신' });
  expect(link.getAttribute('href')).toBe(`/documents/4?quote=${encodeURIComponent('개당 850원으로 합의합니다.')}`);
  expect(JSON.parse(String(fetch.mock.calls[0][1]?.body))).toEqual({ question: '단가 얼마였지?' });
});

it('근거가 없으면 찾지 못했다고 보여 준다', async () => {
  mockAsk(() => Response.json({ found: false, citations: [] }));
  renderAsk();
  ask('계좌번호가 뭐야?');

  expect(await screen.findByText(/^찾지 못했습니다/)).toBeTruthy();
  expect(screen.queryByRole('link')).toBeNull();
});

it('검색 모델을 쓸 수 없으면 이유를 알린다', async () => {
  mockAsk(() => Response.json({ code: 'EMBEDDING_UNAVAILABLE', message: '연결 실패' }, { status: 503 }));
  renderAsk();
  ask('단가?');

  expect((await screen.findByRole('alert')).textContent).toContain('Ollama');
});

it('원문을 보고 돌아와도 마지막 답이 남는다', async () => {
  mockAsk(() => Response.json(found));
  renderAsk();
  ask('단가?');
  await screen.findByText('개당 850원입니다.');
  cleanup();

  renderAsk();

  expect(screen.getByText('개당 850원입니다.')).toBeTruthy();
});

it('빈 질문은 보낼 수 없다', () => {
  mockAsk(() => Response.json(found));
  renderAsk();

  expect((screen.getByRole('button', { name: '묻기' }) as HTMLButtonElement).disabled).toBe(true);
});
