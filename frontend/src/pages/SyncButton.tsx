import { useEffect, useState } from 'react';
import { getCalendarStatus, syncCalendar } from '../api/client';

/** 달력 위의 동기화 버튼. 구글에서 바꾸거나 지운 것은 이것을 눌러야 들어온다. 연결돼 있을 때만 보인다. */
export default function SyncButton({ onSynced }: { onSynced: () => void }) {
  const [connected, setConnected] = useState(false);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);

  useEffect(() => {
    let ignore = false;
    getCalendarStatus().then(
      (status) => {
        if (!ignore) setConnected(status.connected);
      },
      () => {
        // 상태 오류는 아래 구글 캘린더 영역이 보여 준다.
      },
    );
    return () => {
      ignore = true;
    };
  }, []);

  const sync = async () => {
    setBusy(true);
    setMessage(null);
    try {
      const result = await syncCalendar();
      setMessage(
        `가져옴 ${result.imported ?? 0}건, 구글에서 지워짐 ${result.removed ?? 0}건, ` +
          `구글에 쓸 것 ${result.exportedOrPending ?? 0}건`,
      );
      onSynced();
    } catch (failure) {
      setMessage(`동기화하지 못했습니다: ${failure instanceof Error ? failure.message : String(failure)}`);
    }
    setBusy(false);
  };

  if (!connected) return null;
  return (
    <>
      <button type="button" disabled={busy} onClick={() => void sync()}>
        {busy ? '동기화 중…' : '구글 동기화'}
      </button>
      {message && <span role="status">{message}</span>}
    </>
  );
}
