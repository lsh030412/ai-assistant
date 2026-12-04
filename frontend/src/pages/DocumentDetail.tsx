import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router';
import {
  ApiError,
  getDocument,
  needsCheck,
  reprocessDocument,
  type DocumentDetail as Detail,
} from '../api/client';
import { APPROVAL_STATUS_LABEL } from './approvalLabels';
import RawText from './RawText';
import ReceiptCard from './ReceiptCard';
import AppliedRules from './AppliedRules';
import ReplyDraft from './ReplyDraft';
import { friendlyFailure } from './failureMessage';
import './Inbox.css';
import './DocumentDetail.css';

const POLL_MS = 1500;

const STATUS_LABEL = {
  UPLOADED: '접수됨',
  PROCESSING: '처리 중',
  READY: '완료',
  FAILED: '실패',
} as const;

const ENTITY_TYPE_LABEL: Record<string, string> = {
  company: '거래처',
  person: '사람',
  amount: '금액',
  date: '날짜',
  item: '품목',
};

type State =
  | { kind: 'loading' }
  | { kind: 'ok'; doc: Detail }
  | { kind: 'error'; message: string; notFound: boolean };

function formatDateTime(iso: string, allDay: boolean): string {
  const date = new Date(iso);
  return allDay
    ? date.toLocaleDateString('ko-KR', { dateStyle: 'long', timeZone: 'Asia/Seoul' })
    : date.toLocaleString('ko-KR', { dateStyle: 'long', timeStyle: 'short', timeZone: 'Asia/Seoul' });
}

function Evidence({ text }: { text?: string | null }) {
  if (!text) return null;
  return <blockquote className="evidence">근거: “{text}”</blockquote>;
}

/** AI가 만든 항목의 승인 상태. 처리는 승인함에서 한다. */
function Approval({ status }: { status?: keyof typeof APPROVAL_STATUS_LABEL }) {
  if (!status) return null;
  return (
    <Link to="/approvals" className="badge">
      {APPROVAL_STATUS_LABEL[status]}
    </Link>
  );
}

/** 문서가 바뀌면 상태를 새로 시작하도록 id를 key로 건다. */
export default function DocumentDetailRoute() {
  const { id = '' } = useParams();
  return <DocumentDetail key={id} id={id} />;
}

function DocumentDetail({ id }: { id: string }) {
  const [state, setState] = useState<State>({ kind: 'loading' });
  const [reload, setReload] = useState(0);
  const [reprocessError, setReprocessError] = useState<string | null>(null);
  const hasData = useRef(false);
  const [searchParams] = useSearchParams();

  // 불러오고, 접수·처리 중이면 끝날 때까지 다시 불러온다.
  useEffect(() => {
    let ignore = false;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const load = async () => {
      let retry: boolean;
      try {
        const doc = await getDocument(id);
        if (ignore) return;
        hasData.current = true;
        setState({ kind: 'ok', doc });
        retry = doc.status === 'UPLOADED' || doc.status === 'PROCESSING';
      } catch (error) {
        if (ignore) return;
        retry = hasData.current;
        if (!hasData.current) {
          setState({
            kind: 'error',
            message: error instanceof Error ? error.message : String(error),
            notFound: error instanceof ApiError && error.status === 404,
          });
        }
      }
      if (retry) timer = setTimeout(load, POLL_MS);
    };
    void load();
    return () => {
      ignore = true;
      clearTimeout(timer);
    };
  }, [id, reload]);

  const reprocess = useCallback(async () => {
    setReprocessError(null);
    try {
      await reprocessDocument(id);
      setReload((n) => n + 1);
    } catch (error) {
      setReprocessError(
        error instanceof ApiError && error.status === 409
          ? '이미 다시 처리되었거나 실패한 문서가 아닙니다. 화면을 새로 불러옵니다.'
          : `다시 처리하지 못했습니다: ${error instanceof Error ? error.message : String(error)}`,
      );
      if (error instanceof ApiError && error.status === 409) setReload((n) => n + 1);
    }
  }, [id]);

  if (state.kind === 'loading') return <p role="status">문서를 불러오는 중…</p>;
  if (state.kind === 'error') {
    return (
      <div role="alert">
        <p>
          {state.notFound ? '문서를 찾을 수 없습니다.' : `문서를 불러오지 못했습니다: ${state.message}`}
        </p>
        {!state.notFound && (
          <button type="button" onClick={() => setReload((n) => n + 1)}>
            다시 불러오기
          </button>
        )}
        <p>
          <Link to="/inbox">받은 자료로 돌아가기</Link>
        </p>
      </div>
    );
  }

  const { doc } = state;
  const working = doc.status === 'UPLOADED' || doc.status === 'PROCESSING';
  const tasks = doc.tasks ?? [];
  const events = doc.events ?? [];
  const entities = doc.entities ?? [];
  const warnings = doc.warnings ?? [];

  return (
    <article className="detail">
      <p className="back">
        <Link to="/inbox">← 받은 자료</Link>
      </p>
      <h1>{doc.title ?? doc.originalFilename ?? `문서 ${doc.id}`}</h1>
      <p className="detail-meta">
        <span className={`badge badge-${doc.status.toLowerCase()}`}>{STATUS_LABEL[doc.status]}</span>
        {doc.sender && <> · 보낸 사람 {doc.sender}</>}
        {doc.receivedAt && <> · {formatDateTime(doc.receivedAt, false)}</>}
        {doc.processedBy && <> · 처리: {doc.processedBy === 'cloud' ? '클라우드 모델' : '로컬 모델'}</>}
      </p>

      {working && <p role="status">처리 중입니다… 끝나면 이 화면이 자동으로 바뀝니다.</p>}

      {doc.status === 'FAILED' && (
        <div role="alert">
          {doc.failureReason && friendlyFailure(doc.failureReason) ? (
            <>
              <p>{friendlyFailure(doc.failureReason)}</p>
              <details>
                <summary>자세한 사유</summary>
                <p>{doc.failureReason}</p>
              </details>
            </>
          ) : (
            <p>처리하지 못했습니다: {doc.failureReason ?? '알 수 없는 사유'}</p>
          )}
          <button type="button" onClick={() => void reprocess()}>
            다시 처리
          </button>
          {reprocessError && <p>{reprocessError}</p>}
        </div>
      )}

      {doc.status === 'READY' && (
        <>
          <section aria-label="분류와 요약">
            <h2>분류와 요약</h2>
            {doc.category ? (
              <p>
                분류: <strong>{doc.category}</strong>
                {doc.confidence != null && <> (확신도 {Math.round(doc.confidence * 100)}%)</>}
                {needsCheck(doc.confidence) && <span className="badge badge-check">확인 필요</span>}
              </p>
            ) : (
              <p>분류하지 않았습니다. 글자를 읽지 못한 문서는 분석하지 않습니다.</p>
            )}
            {doc.summary && <p>{doc.summary}</p>}
          </section>

          {doc.receiptId != null && <ReceiptCard receiptId={doc.receiptId} documentId={doc.id} />}
          {doc.draft && <ReplyDraft body={doc.draft.body} />}
          <AppliedRules rules={doc.draft?.appliedStyleRules} />

          <section aria-label="할 일">
            <h2>할 일</h2>
            {tasks.length === 0 ? (
              <p>뽑힌 할 일이 없습니다.</p>
            ) : (
              <ul className="rows">
                {tasks.map((task) => (
                  <li key={task.id}>
                    {task.title}
                    {task.due && <> (기한 {task.due})</>} <Approval status={task.approvalStatus} />
                    <Evidence text={task.evidence} />
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section aria-label="일정">
            <h2>일정</h2>
            {events.length === 0 ? (
              <p>뽑힌 일정이 없습니다.</p>
            ) : (
              <ul className="rows">
                {events.map((event) => (
                  <li key={event.id}>
                    {event.title} — {formatDateTime(event.start, event.allDay)}
                    {event.end && <> ~ {formatDateTime(event.end, event.allDay)}</>}
                    {event.allDay && ' (종일)'}
                    {event.location && <> · {event.location}</>} <Approval status={event.approvalStatus} />
                    <Evidence text={event.evidence} />
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section aria-label="거래처와 금액">
            <h2>거래처·금액</h2>
            {entities.length === 0 ? (
              <p>뽑힌 항목이 없습니다.</p>
            ) : (
              <ul className="rows">
                {entities.map((entity) => (
                  <li key={entity.id}>
                    [{ENTITY_TYPE_LABEL[entity.type] ?? entity.type}] {entity.name}
                    {entity.aliases && entity.aliases.length > 0 && <> (다른 표기: {entity.aliases.join(', ')})</>}
                    <Evidence text={entity.evidence} />
                  </li>
                ))}
              </ul>
            )}
          </section>

          {warnings.length > 0 && (
            <section aria-label="확인할 점">
              <h2>확인할 점</h2>
              <ul className="warnings">
                {warnings.map((warning, index) => (
                  <li key={index}>{warning.reason}</li>
                ))}
              </ul>
            </section>
          )}
        </>
      )}

      {doc.rawText && (
        <section aria-label="원문">
          <h2>원문</h2>
          <RawText text={doc.rawText} quote={searchParams.get('quote')} />
        </section>
      )}
    </article>
  );
}
