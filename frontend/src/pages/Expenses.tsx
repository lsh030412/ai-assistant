import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { ChevronLeftIcon, ChevronRightIcon } from 'lucide-react';
import { listReceipts, type Receipt } from '../api/client';
import { addMonths, today } from './calendarDates';
import { monthExpense } from './homeSummary';
import './Expenses.css';

const won = (value: number) => `${value.toLocaleString('ko-KR')}원`;

function Table({ receipts }: { receipts: Receipt[] }) {
  return (
    <div className="table-scroll">
      <table>
        <thead>
          <tr>
            <th scope="col">날짜</th>
            <th scope="col">가게</th>
            <th scope="col" className="amount">
              금액
            </th>
            <th scope="col">상태</th>
          </tr>
        </thead>
        <tbody>
          {receipts.map((receipt) => (
            <tr key={receipt.id}>
              <td className="nowrap">{receipt.date ? `${Number(receipt.date.slice(5, 7))}/${Number(receipt.date.slice(8))}` : '-'}</td>
              <td>
                {receipt.sourceDocumentId != null ? (
                  <Link to={`/documents/${receipt.sourceDocumentId}`}>{receipt.vendor ?? '상호 없음'}</Link>
                ) : (
                  (receipt.vendor ?? '상호 없음')
                )}
              </td>
              <td className="amount">{receipt.total != null ? won(receipt.total) : '금액 없음'}</td>
              <td>
                {receipt.status === 'REGISTERED' ? (
                  <span className="chip chip-green">등록</span>
                ) : (
                  <Link to="/approvals?tab=receipt" className="chip chip-amber">
                    확인 대기
                  </Link>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** 월별 경비. 합계에는 등록한 영수증만 넣는다. 등록·수정은 승인함에서 한다. */
export default function Expenses() {
  const [receipts, setReceipts] = useState<Receipt[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [reload, setReload] = useState(0);
  const [month, setMonth] = useState(() => today().slice(0, 7));

  useEffect(() => {
    let ignore = false;
    listReceipts().then(
      ({ items }) => {
        if (ignore) return;
        setReceipts(items);
        setError(null);
      },
      (failure: unknown) => {
        if (!ignore) setError(`경비를 불러오지 못했습니다: ${failure instanceof Error ? failure.message : String(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, [reload]);

  const alive = (receipts ?? []).filter((receipt) => receipt.status !== 'REJECTED');
  const ofMonth = alive
    .filter((receipt) => receipt.date?.startsWith(month))
    .sort((a, b) => b.date!.localeCompare(a.date!) || b.id - a.id);
  const undated = alive.filter((receipt) => !receipt.date);
  const { total, count } = monthExpense(ofMonth, month);
  const [year, monthNumber] = month.split('-');

  return (
    <>
      <div className="page-head">
        <h1>경비</h1>
        <div className="month-picker">
          <button type="button" aria-label="이전 달" onClick={() => setMonth(addMonths(month, -1))}>
            <ChevronLeftIcon size={18} aria-hidden="true" />
          </button>
          <strong>
            {year}년 {Number(monthNumber)}월
          </strong>
          <button type="button" aria-label="다음 달" onClick={() => setMonth(addMonths(month, 1))}>
            <ChevronRightIcon size={18} aria-hidden="true" />
          </button>
        </div>
      </div>

      {error && (
        <div role="alert">
          <p>{error}</p>
          <button type="button" onClick={() => setReload((n) => n + 1)}>
            다시 불러오기
          </button>
        </div>
      )}
      {!receipts && !error && <p role="status">경비를 불러오는 중…</p>}

      {receipts && (
        <>
          <div className="expense-stats">
            <section aria-label="월 합계">
              <span className="hint">{Number(monthNumber)}월 합계</span>
              <strong>{won(total)}</strong>
              <span className="hint">{count}건 등록</span>
            </section>
            <section aria-label="확인 대기">
              <span className="hint">확인 대기</span>
              <strong>{ofMonth.filter((receipt) => receipt.status === 'PENDING').length}건</strong>
              <Link to="/approvals?tab=receipt">승인함에서 확인</Link>
            </section>
          </div>

          <section aria-label="영수증 목록" className="expense-list">
            {ofMonth.length === 0 ? <p className="empty">이 달의 영수증이 없어요.</p> : <Table receipts={ofMonth} />}
          </section>

          {undated.length > 0 && (
            <section aria-label="날짜 없음" className="expense-list">
              <h2>날짜 없음</h2>
              <p className="hint">날짜를 읽지 못한 영수증은 어느 달에도 합산하지 않아요.</p>
              <Table receipts={undated} />
            </section>
          )}
        </>
      )}
    </>
  );
}
