import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import Expenses from './Expenses';
import { addMonths, today } from './calendarDates';

const month = today().slice(0, 7);
const last = addMonths(month, -1);

const receipt = (id: number, over: object = {}) => ({
  id,
  status: 'REGISTERED',
  vendor: `가게 ${id}`,
  date: `${month}-0${id}`,
  total: id * 1000,
  sourceDocumentId: id + 100,
  ...over,
});

function renderExpenses(items: unknown[]) {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json({ items, total: items.length }))));
  render(
    <MemoryRouter>
      <Expenses />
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

it('그 달의 등록한 경비만 합하고, 확인 대기는 따로 세고, 거절한 것은 빼고, 최근 날짜부터 보여 준다', async () => {
  renderExpenses([
    receipt(1),
    receipt(2),
    receipt(3, { status: 'PENDING' }),
    receipt(4, { status: 'REJECTED' }),
    receipt(5, { date: `${last}-05` }),
  ]);

  await screen.findByRole('region', { name: '월 합계' });
  expect(card('월 합계').getByText('3,000원')).toBeTruthy();
  expect(card('월 합계').getByText('2건 등록')).toBeTruthy();
  expect(card('확인 대기').getByText('1건')).toBeTruthy();
  const rows = card('영수증 목록').getAllByRole('row').slice(1);
  expect(rows.map((row) => within(row).getAllByRole('link')[0].textContent)).toEqual(['가게 3', '가게 2', '가게 1']);
  expect(within(rows[2]).getByRole('link').getAttribute('href')).toBe('/documents/101');
});

it('달을 바꾸면 그 달의 것을 보여 준다', async () => {
  renderExpenses([receipt(5, { date: `${last}-05` })]);

  expect(await screen.findByText('이 달의 영수증이 없어요.')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: '이전 달' }));
  expect(card('월 합계').getByText('5,000원')).toBeTruthy();
});

it('날짜를 못 읽은 영수증은 따로 모으고, 합계를 못 읽으면 "금액 없음"으로 보여 준다', async () => {
  renderExpenses([receipt(1, { date: undefined, total: undefined, vendor: undefined, status: 'PENDING' })]);

  const undated = within(await screen.findByRole('region', { name: '날짜 없음' }));
  expect(undated.getByRole('link', { name: '상호 없음' })).toBeTruthy();
  expect(undated.getByText('금액 없음')).toBeTruthy();
  expect(card('월 합계').getByText('0원')).toBeTruthy();
});

it('불러오지 못하면 0원으로 속이지 않고 다시 시도할 수 있다', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new TypeError('Failed to fetch'))));
  render(
    <MemoryRouter>
      <Expenses />
    </MemoryRouter>,
  );

  expect((await screen.findByRole('alert')).textContent).toContain('Failed to fetch');
  expect(screen.queryByText('0원')).toBeNull();
  expect(screen.getByRole('button', { name: '다시 불러오기' })).toBeTruthy();
});
