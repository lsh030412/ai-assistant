import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { getCalendarStatus, syncCalendar } from '../api/client';

/** 일정을 바꾼 직후, 저장만으로는 구글에 안 올라간다는 것을 알린다. 구글에 연결돼 있을 때만 보인다. */
export default function SyncNotice({ onSynced }: { onSynced: () => void }) {
  const [connected, setConnected] = useState(false);
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let ignore = false;
    getCalendarStatus().then(
      (status) => {
        if (!ignore) setConnected(status.connected);
      },
      () => {
        // 상태를 못 읽으면 안내를 띄우지 않는다. 아래 구글 캘린더 영역이 오류를 보여 준다.
      },
    );
    return () => {
      ignore = true;
    };
  }, []);

  const sync = async () => {
    setBusy(true);
    setError(null);
    try {
      const synced = await syncCalendar();
      setResult(`동기화했습니다. 구글에 쓸 것 ${synced.exportedOrPending ?? 0}건`);
      onSynced();
    } catch (failure) {
      setError(`동기화하지 못했습니다: ${failure instanceof Error ? failure.message : String(failure)}`);
    }
    setBusy(false);
  };

  if (!connected) return null;
  return (
    <div className="sync-notice">
      {result ? (
        <p role="status">
          {result} · <Link to="/approvals">승인함에서 승인해야 구글에 올라갑니다</Link>
        </p>
      ) : (
        <p>
          구글에는 아직 반영되지 않았습니다. 동기화한 뒤 승인함에서 승인해 주세요.{' '}
          <button type="button" disabled={busy} onClick={() => void sync()}>
            지금 동기화
          </button>
        </p>
      )}
      {error && <p role="alert">{error}</p>}
    </div>
  );
}
