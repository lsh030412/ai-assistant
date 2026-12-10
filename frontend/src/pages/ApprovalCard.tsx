import { useState } from 'react';
import { Link } from 'react-router';
import {
  approveItem,
  CATEGORIES,
  editApproval,
  rejectItem,
  sendReply,
  type ApprovalEdit,
  type ApprovalItem,
  type Category,
} from '../api/client';
import { APPROVAL_STATUS_LABEL, APPROVAL_TYPE_LABEL } from './approvalLabels';
import { dayOf, inputValue, timeLabel, toIso } from './calendarDates';
import DiffView from './DiffView';
import ReceiptCard from './ReceiptCard';
import AppliedRules from './AppliedRules';
import ReplyDraft from './ReplyDraft';

type Props = { item: ApprovalItem; onDone: () => void };

const CALENDAR_OP = { CREATE: '구글에 일정 추가', UPDATE: '구글 일정 수정', DELETE: '구글 일정 삭제' } as const;

/** 승인 항목 하나. 대기 중이면 고치고 승인·거절할 수 있고, 처리한 것은 결과만 보인다. */
export default function ApprovalCard({ item, onDone }: Props) {
  const pending = item.status === 'PENDING';
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);

  const [body, setBody] = useState(item.bodyOriginal ?? '');
  const [taskTitle, setTaskTitle] = useState(item.task?.title ?? '');
  const [due, setDue] = useState(item.task?.due ?? '');
  const allDay = item.event?.allDay ?? false;
  const [eventTitle, setEventTitle] = useState(item.event?.title ?? '');
  const [start, setStart] = useState(inputValue(item.event?.start, allDay));
  const [end, setEnd] = useState(inputValue(item.event?.end, allDay));
  const [category, setCategory] = useState<Category | ''>(item.suggestedCategory ?? item.category ?? '');

  /** 고친 것이 있으면 수정 후 승인에 보낼 값, 없으면 null */
  const edited = (): ApprovalEdit | null => {
    switch (item.type) {
      case 'draft':
        return body !== (item.bodyOriginal ?? '') ? { bodyFinal: body } : null;
      case 'task':
        return item.task && (taskTitle !== item.task.title || due !== (item.task.due ?? ''))
          ? {
              task: {
                title: taskTitle,
                due: due || undefined,
                done: item.task.done,
                note: item.task.note ?? undefined,
              },
            }
          : null;
      case 'event':
        return item.event &&
          (eventTitle !== item.event.title ||
            start !== inputValue(item.event.start, allDay) ||
            end !== inputValue(item.event.end, allDay))
          ? {
              event: {
                title: eventTitle,
                start: toIso(start, allDay),
                end: end ? toIso(end, allDay) : undefined,
                allDay,
                location: item.event.location ?? undefined,
                note: item.event.note ?? undefined,
              },
            }
          : null;
      case 'category':
        return category && category !== item.suggestedCategory ? { category } : null;
      default:
        return null;
    }
  };

  const run = async (action: () => Promise<unknown>) => {
    setBusy(true);
    setError(null);
    try {
      await action();
      onDone();
    } catch (failure) {
      setError(`처리하지 못했습니다: ${failure instanceof Error ? failure.message : String(failure)}`);
    }
    setBusy(false);
  };

  const changed = pending && edited() !== null;
  const approve = () => {
    const change = edited();
    return run(() => (change ? editApproval(item.id, change) : approveItem(item.id)));
  };

  return (
    <article className="approval" aria-label={`${APPROVAL_TYPE_LABEL[item.type]}: ${item.title}`}>
      <h3>
        <span className={`badge badge-${item.status.toLowerCase()}`}>{APPROVAL_STATUS_LABEL[item.status]}</span>{' '}
        {item.type === 'event' && '[일정] '}
        {item.title}
      </h3>
      {item.documentId != null && (
        <p className="hint">
          <Link to={`/documents/${item.documentId}`}>원문 문서 보기</Link>
        </p>
      )}
      {item.evidence && <blockquote className="evidence">근거: “{item.evidence}”</blockquote>}

      {item.type === 'draft' && (
        <>
          {item.sentAt ? (
            <p role="status">
              {item.sendTo}에게 보냈습니다 · {new Date(item.sentAt).toLocaleString('ko-KR')}
            </p>
          ) : pending && item.sendTo ? (
            <p className="hint">
              받는 사람: <strong>{item.sendTo}</strong> · ‘승인’만 누르면 보내지 않습니다.
              {!item.sendReady && (
                <>
                  {' '}
                  여기서 바로 보내려면 <Link to="/settings">설정</Link>에서 Gmail을 다시 연결해 보내기를 허용하세요.
                </>
              )}
            </p>
          ) : (
            <p className="hint">승인해도 발송되지 않습니다.</p>
          )}
          <AppliedRules rules={item.appliedStyleRules} />
          {item.status === 'EDITED' && (
            <p className="hint">
              고친 내용에서 배운 말투 규칙은 잠시 뒤 <Link to="/style">말투 화면</Link>에 나옵니다.
            </p>
          )}
          {pending ? (
            <>
              <textarea aria-label="답장 본문" rows={6} value={body} onChange={(e) => setBody(e.target.value)} />
              {changed && <DiffView before={item.bodyOriginal ?? ''} after={body} />}
            </>
          ) : item.status === 'REJECTED' ? (
            <pre className="raw-text">{item.bodyOriginal}</pre>
          ) : (
            <>
              {item.status === 'EDITED' && <DiffView before={item.bodyOriginal ?? ''} after={item.bodyFinal ?? ''} />}
              {/* 승인한 최종 본문. 복사만 할 수 있다. */}
              <ReplyDraft body={item.bodyFinal ?? ''} />
            </>
          )}
        </>
      )}

      {item.type === 'task' && (
        <div className="approval-fields">
          <label>
            할 일
            <input value={taskTitle} disabled={!pending} onChange={(e) => setTaskTitle(e.target.value)} />
          </label>
          <label>
            기한
            <input type="date" value={due} disabled={!pending} onChange={(e) => setDue(e.target.value)} />
          </label>
        </div>
      )}

      {item.type === 'event' && (
        <p className="hint">구글 캘린더가 연결돼 있으면 승인할 때 구글에도 올라갑니다.</p>
      )}

      {item.type === 'event' && (
        <div className="approval-fields">
          <label>
            일정
            <input value={eventTitle} disabled={!pending} onChange={(e) => setEventTitle(e.target.value)} />
          </label>
          <label>
            시작
            <input
              type={allDay ? 'date' : 'datetime-local'}
              value={start}
              disabled={!pending}
              onChange={(e) => setStart(e.target.value)}
            />
          </label>
          <label>
            끝
            <input
              type={allDay ? 'date' : 'datetime-local'}
              value={end}
              disabled={!pending}
              onChange={(e) => setEnd(e.target.value)}
            />
          </label>
        </div>
      )}

      {item.type === 'calendar' && item.event && (
        <>
          <p>
            <strong>{item.calendarOp && CALENDAR_OP[item.calendarOp]}</strong> · {dayOf(item.event.start)}{' '}
            {timeLabel(item.event)}
            {item.event.location && ` @${item.event.location}`}
          </p>
          <p className="hint">승인하면 전용 구글 캘린더에 씁니다. 초대는 보내지 않습니다.</p>
        </>
      )}

      {item.type === 'category' && (
        <div className="approval-fields">
          {item.confidence != null && <p>AI 확신도 {Math.round(item.confidence * 100)}%</p>}
          <label>
            분류
            <select
              value={pending ? category : (item.category ?? '')}
              disabled={!pending}
              onChange={(e) => setCategory(e.target.value as Category)}
            >
              {CATEGORIES.map((name) => (
                <option key={name}>{name}</option>
              ))}
            </select>
          </label>
        </div>
      )}

      {item.type === 'receipt' &&
        item.receipt &&
        item.documentId != null && (
          <ReceiptCard
            receiptId={item.receipt.id}
            documentId={item.documentId}
            onRegister={
              pending
                ? (update, receiptChanged) =>
                    run(() =>
                      receiptChanged ? editApproval(item.id, { receipt: update }) : approveItem(item.id),
                    )
                : undefined
            }
          />
        )}

      {pending && confirming && item.sendTo && (
        <div role="group" aria-label="보내기 확인">
          <p>
            <strong>{item.sendTo}</strong>에게 위 내용으로 메일을 보냅니다. 보낸 메일은 되돌릴 수 없습니다.
          </p>
          <p>
            <button
              type="button"
              className="btn-primary"
              disabled={busy}
              onClick={() => void run(() => sendReply(item.id, item.sendTo!, body))}
            >
              보내기
            </button>{' '}
            <button type="button" disabled={busy} onClick={() => setConfirming(false)}>
              취소
            </button>
          </p>
        </div>
      )}

      {pending && !confirming && (
        <p>
          {item.sendTo && item.sendReady && (
            <>
              <button type="button" disabled={busy || !body.trim()} onClick={() => setConfirming(true)}>
                승인하고 보내기
              </button>{' '}
            </>
          )}
          {item.type !== 'receipt' && (
            <button type="button" className="btn-primary" disabled={busy} onClick={() => void approve()}>
              {changed ? '수정 후 승인' : '승인'}
            </button>
          )}{' '}
          <button type="button" disabled={busy} onClick={() => void run(() => rejectItem(item.id))}>
            거절
          </button>
        </p>
      )}
      {error && <p role="alert">{error}</p>}
    </article>
  );
}
