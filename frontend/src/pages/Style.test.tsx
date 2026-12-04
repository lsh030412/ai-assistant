import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import Style from './Style';

const rules = [
  { id: 2, text: '담당자님으로 부른다', scope: '가람상사', active: false, evidence: '담당자님', sourceDocumentId: 7 },
  { id: 1, text: '끝에 감사 인사를 붙인다', active: true },
];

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
      if (method === 'PUT') return Promise.resolve(Response.json(rules[0]));
      return Promise.resolve(Response.json({ items: rules, total: 2 }));
    }),
  );
  return calls;
}

const renderStyle = () =>
  render(
    <MemoryRouter>
      <Style />
    </MemoryRouter>,
  );

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

it('규칙과 대상, 근거를 보여 주고 켤 수 있다', async () => {
  const calls = mockServer();
  renderStyle();

  expect(await screen.findByText('가람상사')).toBeTruthy();
  expect(screen.getByText('모든 거래처')).toBeTruthy();
  expect(screen.getByRole('link', { name: '원문' })).toHaveProperty('pathname', '/documents/7');
  fireEvent.click(screen.getByRole('button', { name: '켜기' }));

  await waitFor(() => expect(calls.find((c) => c.method === 'PUT')?.body).toEqual({ active: true }));
});

it('내용을 고쳐 저장하고, 확인한 뒤에만 지운다', async () => {
  const calls = mockServer();
  const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
  renderStyle();

  fireEvent.change(await screen.findByLabelText('규칙 1 내용'), { target: { value: '짧게 쓴다' } });
  fireEvent.click(screen.getByRole('button', { name: '내용 저장' }));
  await waitFor(() => expect(calls.find((c) => c.method === 'PUT')?.body).toEqual({ text: '짧게 쓴다' }));

  const remove = () => screen.getAllByRole('button', { name: '삭제' })[0] as HTMLButtonElement;
  await waitFor(() => expect(remove().disabled).toBe(false));
  fireEvent.click(remove());
  expect(calls.some((c) => c.method === 'DELETE')).toBe(false);
  confirm.mockReturnValue(true);
  fireEvent.click(remove());
  await waitFor(() => expect(calls.find((c) => c.method === 'DELETE')?.path).toBe('/api/style-rules/2'));
});
