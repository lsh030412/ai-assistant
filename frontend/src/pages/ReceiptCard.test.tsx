import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import ReceiptCard from './ReceiptCard';
import ReplyDraft from './ReplyDraft';

const receipt = {
  id: 5,
  status: 'PENDING',
  sourceDocumentId: 9,
  vendor: '다온포장',
  date: '2026-11-05',
  total: 70000,
  items: [{ name: '새틴 리본', quantity: 15, price: 5000 }],
  warnings: [{ field: 'total', reason: '품목 합 75,000원이 합계 70,000원과 다릅니다.' }],
};

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

it('원본 이미지와 필드를 보이고 경고가 있는 필드를 표시한다', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json(receipt))));
  render(<ReceiptCard receiptId={5} documentId={9} />);

  const total = (await screen.findByLabelText('합계(원)')) as HTMLInputElement;
  expect(total.value).toBe('70000');
  expect(total.getAttribute('aria-invalid')).toBe('true');
  expect(screen.getByLabelText('상호').getAttribute('aria-invalid')).toBe('false');
  expect(screen.getByRole('img', { name: '영수증 원본' }).getAttribute('src')).toBe(
    'http://api.test/api/documents/9/original',
  );
  expect(screen.getByRole('list', { name: '영수증 경고' }).textContent).toContain('다릅니다');
  expect(screen.queryByRole('button', { name: /발송|보내기|등록/ })).toBeNull();
});

it('할인 줄(음수 단가)이 있어도 경비로 등록할 수 있다', async () => {
  const discounted = {
    ...receipt,
    total: 3000,
    items: [
      { name: '헛개차', quantity: 2, price: 2500 },
      { name: '상품 할인', quantity: 1, price: -2000 },
    ],
    warnings: [],
  };
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(Response.json(discounted))));
  const onRegister = vi.fn(() => Promise.resolve());
  render(<ReceiptCard receiptId={5} documentId={9} onRegister={onRegister} />);

  fireEvent.click(await screen.findByRole('button', { name: '경비로 등록' }));
  expect(onRegister).toHaveBeenCalledTimes(1);
});

it('고쳐서 저장하면 전체 필드를 PUT으로 보내고 경고를 갱신한다', async () => {
  const fetchMock = vi.fn((_input: RequestInfo | URL, init?: RequestInit) =>
    Promise.resolve(
      Response.json(init?.method === 'PUT' ? { ...receipt, total: 75000, warnings: [] } : receipt),
    ),
  );
  vi.stubGlobal('fetch', fetchMock);
  render(<ReceiptCard receiptId={5} documentId={9} />);

  fireEvent.change(await screen.findByLabelText('합계(원)'), { target: { value: '75000' } });
  fireEvent.click(screen.getByRole('button', { name: '저장' }));

  expect(await screen.findByText('저장했습니다.')).toBeTruthy();
  const [url, init] = fetchMock.mock.calls[1];
  expect(String(url)).toBe('http://api.test/api/receipts/5');
  expect(JSON.parse(String(init?.body))).toEqual({
    vendor: '다온포장',
    date: '2026-11-05',
    total: 75000,
    items: [{ name: '새틴 리본', quantity: 15, price: 5000 }],
  });
  expect(screen.queryByRole('list', { name: '영수증 경고' })).toBeNull();
});

it('저장에 실패하면 알려 주고 입력한 값을 남긴다', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn((_input: RequestInfo | URL, init?: RequestInit) =>
      Promise.resolve(
        init?.method === 'PUT'
          ? Response.json({ code: 'CONFLICT', message: '확인 대기 상태만 고칠 수 있습니다.' }, { status: 409 })
          : Response.json(receipt),
      ),
    ),
  );
  render(<ReceiptCard receiptId={5} documentId={9} />);

  fireEvent.change(await screen.findByLabelText('상호'), { target: { value: '다온' } });
  fireEvent.click(screen.getByRole('button', { name: '저장' }));

  expect((await screen.findByRole('alert')).textContent).toContain('확인 대기');
  expect((screen.getByLabelText('상호') as HTMLInputElement).value).toBe('다온');
});

it('초안은 발송되지 않는다고 알리고 복사만 할 수 있다', async () => {
  const writeText = vi.fn(() => Promise.resolve());
  vi.stubGlobal('navigator', { clipboard: { writeText } });
  render(<ReplyDraft body={'안녕하세요.\n[확인 필요]'} />);

  const section = screen.getByRole('region', { name: '답장 초안' });
  expect(section.textContent).toContain('자동으로 발송되지 않습니다');
  expect(within(section).getAllByRole('button')).toHaveLength(1);
  fireEvent.click(screen.getByRole('button', { name: '복사' }));
  expect(await screen.findByText('복사했습니다.')).toBeTruthy();
  expect(writeText).toHaveBeenCalledWith('안녕하세요.\n[확인 필요]');
});
