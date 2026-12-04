import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import {
  CalendarIcon,
  ListTodoIcon,
  MailIcon,
  ReceiptTextIcon,
  RefreshCwIcon,
  TagIcon,
} from 'lucide-react';
import { getBriefing, listApprovals, listEvents, listReceipts, type ApprovalItem } from '../api/client';
import { APPROVAL_TYPE_LABEL } from './approvalLabels';
import { timeLabel, today } from './calendarDates';
import { monthExpense, todaysEvents } from './homeSummary';
import UploadBox from './UploadBox';
import '../styles/home.css';

type Load<T> = { data?: T; failed: boolean };

/** 한 부분씩 따로 불러온다. 한 곳이 실패해도 나머지는 보인다. */
function useLoad<T>(load: () => Promise<T>, reload: number): Load<T> {
  const [state, setState] = useState<Load<T>>({ failed: false });
  useEffect(() => {
    let ignore = false;
    load().then(
      (data) => !ignore && setState({ data, failed: false }),
      () => !ignore && setState({ failed: true }),
    );
    return () => {
      ignore = true;
    };
  }, [load, reload]);
  return state;
}

const TYPE_ICON = {
  draft: MailIcon,
  receipt: ReceiptTextIcon,
  task: ListTodoIcon,
  event: CalendarIcon,
  category: TagIcon,
  calendar: CalendarIcon,
} as const;

const TAB_OF: Record<ApprovalItem['type'], string> = {
  draft: 'draft',
  receipt: 'receipt',
  task: 'task',
  event: 'task',
  category: 'category',
  calendar: 'calendar',
};

const won = (value: number) => `${value.toLocaleString('ko-KR')}원`;

function Value<T>({ state, children }: { state: Load<T>; children: (data: T) => React.ReactNode }) {
  if (state.data !== undefined) return children(state.data);
  return <p className="hint">{state.failed ? '불러오지 못했어요' : '불러오는 중…'}</p>;
}

export default function Home() {
  const [reload, setReload] = useState(0);
  const approvals = useLoad(listApprovals, reload);
  const receipts = useLoad(listReceipts, reload);
  const events = useLoad(listEvents, reload);
  const briefing = useLoad(getBriefing, reload);
  const [uploaded, setUploaded] = useState(false);
  const day = today();

  const pending = approvals.data?.items.filter((item) => item.status === 'PENDING');
  const byType = Object.entries(APPROVAL_TYPE_LABEL)
    .map(([type, label]) => ({ label, count: pending?.filter((item) => item.type === type).length ?? 0 }))
    .filter(({ count }) => count > 0)
    .map(({ label, count }) => `${label} ${count}`)
    .join(' · ');
  const failed = approvals.failed || receipts.failed || events.failed || briefing.failed;

  const heading = !pending
    ? approvals.failed
      ? '오늘 할 일을 불러오지 못했어요'
      : '오늘 할 일을 확인하고 있어요'
    : pending.length === 0
      ? '지금 확인할 일이 없어요'
      : `확인할 일이 ${pending.length}건 있어요`;

  return (
    <>
      <h1>{heading}</h1>
      {failed && (
        <p role="alert">
          일부를 불러오지 못했어요. 서버가 켜져 있는지 확인해 주세요.{' '}
          <button type="button" onClick={() => setReload((n) => n + 1)}>
            <RefreshCwIcon size={16} aria-hidden="true" /> 다시 시도
          </button>
        </p>
      )}

      <div className="home-stats">
        <section aria-label="승인 대기">
          <p className="stat-name">승인 대기</p>
          <Value state={approvals}>
            {() => (
              <>
                <p className="stat">{pending!.length}건</p>
                <p className="hint">{byType || '모두 처리했어요'}</p>
              </>
            )}
          </Value>
        </section>
        <section aria-label="이번 달 경비">
          <p className="stat-name">
            <Link to="/expenses">이번 달 경비</Link>
          </p>
          <Value state={receipts}>
            {({ items }) => {
              const { total, count } = monthExpense(items, day.slice(0, 7));
              return (
                <>
                  <p className="stat">{won(total)}</p>
                  <p className="hint">영수증 {count}장 등록</p>
                </>
              );
            }}
          </Value>
        </section>
        <section aria-label="오늘 일정">
          <p className="stat-name">오늘 일정</p>
          <Value state={events}>
            {({ items }) => {
              const list = todaysEvents(items, day);
              return (
                <>
                  <p className="stat">{list.length}건</p>
                  <p className="hint">{list[0] ? `${timeLabel(list[0])} ${list[0].title}` : '일정이 없어요'}</p>
                </>
              );
            }}
          </Value>
        </section>
      </div>

      <div className="home-columns">
        <section aria-label="먼저 처리하면 좋아요">
          <h2>먼저 처리하면 좋아요</h2>
          <Value state={approvals}>
            {() =>
              pending!.length === 0 ? (
                <p className="empty">자료를 올리면 할 일과 영수증을 찾아 여기에 보여 드려요.</p>
              ) : (
                <ul className="todo">
                  {pending!.slice(0, 5).map((item) => {
                    const Icon = TYPE_ICON[item.type];
                    return (
                      <li key={item.id}>
                        <span className="todo-icon">
                          <Icon size={20} aria-hidden="true" />
                        </span>
                        <span className="todo-text">
                          <strong>{item.title ?? APPROVAL_TYPE_LABEL[item.type]}</strong>
                          <span className="hint">{APPROVAL_TYPE_LABEL[item.type]}</span>
                        </span>
                        <Link
                          className="todo-go"
                          to={`/approvals?tab=${TAB_OF[item.type]}`}
                          aria-label={`${item.title ?? APPROVAL_TYPE_LABEL[item.type]} 확인`}
                        >
                          확인
                        </Link>
                      </li>
                    );
                  })}
                </ul>
              )
            }
          </Value>
        </section>

        <div>
          <section aria-label="오늘 브리핑">
            <h2>오늘 브리핑</h2>
            <Value state={briefing}>
              {({ text, alerts }) => (
                <>
                  <p>{text}</p>
                  {alerts.length > 0 && (
                    <ul className="home-alerts">
                      {alerts.slice(0, 3).map((alert) => (
                        <li key={alert.id}>{alert.title}</li>
                      ))}
                    </ul>
                  )}
                </>
              )}
            </Value>
            <Link to="/alerts">알림 모두 보기</Link>
          </section>
          <section aria-label="자료 올리기">
            <h2>자료 올리기</h2>
            <UploadBox
              onUploaded={() => {
                setUploaded(true);
                setReload((n) => n + 1);
              }}
            />
            {uploaded && (
              <p>
                <Link to="/inbox">받은 자료에서 처리 상태 보기</Link>
              </p>
            )}
          </section>
        </div>
      </div>
    </>
  );
}
