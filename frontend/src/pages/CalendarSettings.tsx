import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { getCalendarConnect, getCalendarStatus, syncCalendar, type IntegrationStatus } from '../api/client';

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

/** 구글 캘린더 연결 상태, 연결, 동기화. 앱 → 구글 쓰기는 자율 단계에 따라 승인함을 거친다. */
export default function CalendarSettings({ onSynced }: { onSynced?: () => void }) {
  const [params] = useSearchParams();
  const returned = params.get('calendar');
  const [status, setStatus] = useState<IntegrationStatus | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let ignore = false;
    getCalendarStatus().then(
      (loaded) => {
        if (!ignore) setStatus(loaded);
      },
      (failure: unknown) => {
        if (!ignore) setError(`구글 캘린더 상태를 불러오지 못했습니다: ${text(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, []);

  const connect = async () => {
    setBusy(true);
    setError(null);
    try {
      window.location.assign((await getCalendarConnect()).authUrl);
    } catch (failure) {
      setError(`구글 캘린더 연결을 시작하지 못했습니다: ${text(failure)}`);
      setBusy(false);
    }
  };

  const sync = async () => {
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      const result = await syncCalendar();
      setMessage(
        `가져옴 ${result.imported ?? 0}건, 구글에서 지워짐 ${result.removed ?? 0}건, ` +
          `구글에 쓸 것 ${result.exportedOrPending ?? 0}건`,
      );
      onSynced?.();
    } catch (failure) {
      setError(`동기화하지 못했습니다: ${text(failure)}`);
    }
    try {
      setStatus(await getCalendarStatus());
    } catch {
      // 상태를 못 읽어도 위의 동기화 결과는 남긴다.
    }
    setBusy(false);
  };

  return (
    <section aria-label="구글 캘린더">
      <h2>구글 캘린더</h2>
      {returned === 'connected' && <p role="status">구글 캘린더를 연결했습니다.</p>}
      {returned === 'failed' && <p role="alert">구글 캘린더 연결에 실패했거나 취소했습니다.</p>}
      <p>
        전용 테스트 캘린더 하나만 읽고 씁니다. 참석자를 넣거나 초대를 보내지 않습니다. 직접 추가·수정·삭제한 일정과 승인한
        일정은 바로 구글에 씁니다. .ics로 가져온 일정은 동기화할 때 자율 단계(기본: 승인 필요)를 따릅니다. 구글에서 바꾼 것은 달력 화면이
        열려 있으면 자동으로 들어옵니다.
      </p>
      {status && (
        <>
          <p>
            {status.connected ? '연결됨' : '연결 안 됨'}
            {status.lastSyncAt && ` · 마지막 동기화 ${new Date(status.lastSyncAt).toLocaleString('ko-KR')}`}
          </p>
          {status.message && <p>{status.message}</p>}
          <button type="button" disabled={busy} onClick={() => void connect()}>
            {status.connected ? '캘린더 다시 연결' : '구글 캘린더 연결'}
          </button>{' '}
          {status.connected && (
            <button type="button" disabled={busy} onClick={() => void sync()}>
              캘린더 동기화
            </button>
          )}
        </>
      )}
      {message && (
        <p role="status">
          {message} · <Link to="/approvals">승인함 보기</Link>
        </p>
      )}
      {error && <p role="alert">{error}</p>}
    </section>
  );
}
