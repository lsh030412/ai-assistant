import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router';
import { listActions, listApprovals, undoAction, type ActionLog, type ApprovalItem } from '../api/client';
import ApprovalCard from './ApprovalCard';
import './Inbox.css';
import './DocumentDetail.css';
import './Approvals.css';

const TABS = [
  { key: 'draft', label: '초안', types: ['draft'] },
  { key: 'receipt', label: '영수증', types: ['receipt'] },
  { key: 'task', label: '할 일·일정', types: ['task', 'event'] },
  { key: 'category', label: '분류', types: ['category'] },
  { key: 'calendar', label: '구글 캘린더', types: ['calendar'] },
] as const;

type TabKey = (typeof TABS)[number]['key'];

const formatTime = (iso: string) =>
  new Date(iso).toLocaleString('ko-KR', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Seoul' });

/** 승인함: 대기 항목을 확인해 처리하고, 실행 이력에서 되돌린다. */
export default function Approvals() {
  const [data, setData] = useState<{ items: ApprovalItem[]; actions: ActionLog[] } | null>(null);
  const [params] = useSearchParams();
  // 홈에서 넘어오면 해당 탭을 연다. 모르는 값은 무시한다.
  const [tab, setTab] = useState<TabKey>(() => TABS.find((t) => t.key === params.get('tab'))?.key ?? 'draft');
  const [reload, setReload] = useState(0);
  const [error, setError] = useState<string | null>(null);
  const [undoError, setUndoError] = useState<string | null>(null);

  useEffect(() => {
    let ignore = false;
    Promise.all([listApprovals(), listActions()]).then(
      ([approvals, actions]) => {
        if (ignore) return;
        setData({ items: approvals.items, actions: actions.items });
        setError(null);
      },
      (failure: unknown) => {
        if (!ignore) setError(`승인함을 불러오지 못했습니다: ${failure instanceof Error ? failure.message : String(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, [reload]);

  const refresh = () => setReload((n) => n + 1);

  const undo = async (id: number) => {
    setUndoError(null);
    try {
      await undoAction(id);
    } catch (failure) {
      setUndoError(`되돌리지 못했습니다: ${failure instanceof Error ? failure.message : String(failure)}`);
    }
    refresh();
  };

  const of = (key: TabKey) => {
    const types: readonly string[] = TABS.find((t) => t.key === key)!.types;
    return (data?.items ?? []).filter((item) => types.includes(item.type));
  };
  const shown = of(tab);
  const pending = shown.filter((item) => item.status === 'PENDING');
  const done = shown.filter((item) => item.status !== 'PENDING');

  return (
    <div className="detail">
      <h1>승인</h1>
      {error && (
        <div role="alert">
          <p>{error}</p>
          <button type="button" onClick={refresh}>
            다시 불러오기
          </button>
        </div>
      )}
      {!data && !error && <p role="status">승인함을 불러오는 중…</p>}
      {data && (
        <>
          <div role="tablist" className="tabs">
            {TABS.map((t) => (
              <button key={t.key} type="button" role="tab" aria-selected={tab === t.key} onClick={() => setTab(t.key)}>
                {t.label} ({of(t.key).filter((item) => item.status === 'PENDING').length})
              </button>
            ))}
          </div>
          <section aria-label="대기 중" className="plain">
            {pending.length === 0 && <p>대기 중인 항목이 없습니다.</p>}
            {pending.map((item) => (
              <ApprovalCard key={`${item.id}-${item.status}`} item={item} onDone={refresh} />
            ))}
          </section>
          {done.length > 0 && (
            <details>
              <summary>처리한 항목 {done.length}개</summary>
              {done.map((item) => (
                <ApprovalCard key={`${item.id}-${item.status}`} item={item} onDone={refresh} />
              ))}
            </details>
          )}
          <section aria-label="실행 이력">
            <h2>실행 이력</h2>
            {undoError && <p role="alert">{undoError}</p>}
            {data.actions.length === 0 ? (
              <p>아직 처리한 것이 없습니다.</p>
            ) : (
              <ul>
                {data.actions.map((action) => (
                  <li key={action.id}>
                    {formatTime(action.at)} · {action.summary}
                    {action.autonomy === 'AUTO' && <span className="badge">자동</span>}
                    {action.autonomy === 'NOTIFY' && <span className="badge badge-check">자동 처리 알림</span>}
                    {action.undoable ? (
                      <button type="button" onClick={() => void undo(action.id)}>
                        되돌리기
                      </button>
                    ) : (
                      <span className="hint">{action.undoneAt ? ' (되돌림)' : ' (되돌릴 수 없음)'}</span>
                    )}
                  </li>
                ))}
              </ul>
            )}
          </section>
        </>
      )}
    </div>
  );
}
