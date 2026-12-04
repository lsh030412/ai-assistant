import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router';
import { getBriefing, listAlerts, scanAlerts, snoozeAlert, type Alert, type Briefing } from '../api/client';
import { addDays, today, toIso } from './calendarDates';
import './Inbox.css';
import './DocumentDetail.css';

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

const KIND_LABEL = { DEADLINE: '마감 임박', EVENT_CONFLICT: '일정 겹침', UNANSWERED: '미답장' } as const;

const SNOOZE = [
  { label: '1시간 뒤', until: () => new Date(Date.now() + 3_600_000).toISOString() },
  { label: '내일 9시', until: () => toIso(`${addDays(today(), 1)}T09:00`, false) },
] as const;

const when = (iso: string) => new Date(iso).toLocaleString('ko-KR', { timeZone: 'Asia/Seoul' });

function Target({ alert }: { alert: Alert }) {
  return alert.targetType === 'document' ? (
    <Link to={`/documents/${alert.targetId}`}>메일 보기</Link>
  ) : (
    <Link to="/calendar">캘린더 보기</Link>
  );
}

/** 오늘 브리핑과 알림 목록(급한 순). 알림은 앱 화면에만 보인다. */
export default function Alerts() {
  const [alerts, setAlerts] = useState<Alert[] | null>(null);
  const [snoozed, setSnoozed] = useState<Alert[]>([]);
  const [briefing, setBriefing] = useState<Briefing | null>(null);
  const [briefingError, setBriefingError] = useState<string | null>(null);
  const [reload, setReload] = useState(0);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const refresh = useCallback(() => setReload((n) => n + 1), []);

  useEffect(() => {
    let ignore = false;
    Promise.all([listAlerts('ACTIVE'), listAlerts('SNOOZED')]).then(
      ([active, later]) => {
        if (ignore) return;
        setAlerts(active.items);
        setSnoozed(later.items);
        setError(null);
      },
      (failure: unknown) => {
        if (!ignore) setError(`알림을 불러오지 못했습니다: ${text(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, [reload]);

  // 글은 모델이 쓰므로 늦을 수 있다. 알림 목록과 따로 불러온다.
  useEffect(() => {
    let ignore = false;
    getBriefing().then(
      (loaded) => {
        if (ignore) return;
        setBriefing(loaded);
        setBriefingError(null);
      },
      (failure: unknown) => {
        if (!ignore) setBriefingError(`브리핑을 불러오지 못했습니다: ${text(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, [reload]);

  const run = async (action: () => Promise<string | null>) => {
    setBusy(true);
    setMessage(null);
    setError(null);
    try {
      setMessage(await action());
      refresh();
    } catch (failure) {
      setError(text(failure));
    }
    setBusy(false);
  };

  const scan = () =>
    run(async () => {
      const result = await scanAlerts();
      return `점검했습니다. 새 알림 ${result.created}건`;
    });

  return (
    <div className="detail">
      <h1>알림</h1>

      <section aria-label="오늘 브리핑">
        <h2>오늘 브리핑{briefing && ` · ${briefing.date}`}</h2>
        {!briefing && !briefingError && <p role="status">브리핑을 만드는 중…</p>}
        {briefingError && <p role="alert">{briefingError}</p>}
        {briefing && (
          <>
            <p>{briefing.text}</p>
            <p className="hint">
              오늘까지 마감 {briefing.counts.dueToday} · 답장 필요 {briefing.counts.needReply} · 오늘 일정{' '}
              {briefing.counts.eventsToday} · 내일 일정 {briefing.counts.eventsTomorrow} · 겹침{' '}
              {briefing.counts.conflicts}
              {briefing.source === 'llm' ? ' · 문장은 AI가 썼습니다' : ' · 규칙으로 만든 문장입니다'}
            </p>
          </>
        )}
      </section>

      <section aria-label="알림">
        <h2>알림</h2>
        <button type="button" disabled={busy} onClick={() => void scan()}>
          {busy ? '처리 중…' : '지금 점검'}
        </button>
        {message && <p role="status">{message}</p>}
        {error && <p role="alert">{error}</p>}
        {alerts?.length === 0 && <p>지금 챙길 알림이 없습니다.</p>}
        <ol className="rows">
          {alerts?.map((alert) => (
            <li key={alert.id}>
              <p>
                <span className="chip chip-amber">{KIND_LABEL[alert.kind]}</span> <strong>{alert.title}</strong>
              </p>
              <p className="hint">{alert.detail}</p>
              <p>
                <Target alert={alert} />{' '}
                {SNOOZE.map((option) => (
                  <button
                    type="button"
                    key={option.label}
                    disabled={busy}
                    aria-label={`${alert.title} ${option.label}로 미루기`}
                    onClick={() =>
                      void run(async () => {
                        await snoozeAlert(alert.id, option.until());
                        return `${option.label}까지 미뤘습니다.`;
                      })
                    }
                  >
                    {option.label}
                  </button>
                ))}
              </p>
            </li>
          ))}
        </ol>
      </section>

      {snoozed.length > 0 && (
        <section aria-label="미룬 알림">
          <h2>미룬 알림</h2>
          <ul className="rows">
            {snoozed.map((alert) => (
              <li key={alert.id}>
                {alert.title}
                {alert.snoozedUntil && <span className="hint"> {when(alert.snoozedUntil)}에 다시 표시</span>}
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  );
}
