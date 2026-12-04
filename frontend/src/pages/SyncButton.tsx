import { useEffect, useRef, useState } from 'react';
import { getCalendarStatus, syncCalendar } from '../api/client';

/** 구글은 이 컴퓨터로 알려 줄 수 없어, 화면이 열려 있는 동안 주기적으로 확인한다. */
const EVERY_MS = 30_000;

const text = (failure: unknown) => (failure instanceof Error ? failure.message : String(failure));

/**
 * 달력의 구글 동기화. 화면을 열 때, 이 창으로 돌아올 때, 열어 둔 동안 30초마다 스스로 확인하고 버튼으로도 한다.
 * 연결돼 있을 때만 보인다.
 */
export default function SyncButton({ onSynced }: { onSynced: () => void }) {
  const [connected, setConnected] = useState(false);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const running = useRef(false);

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

  useEffect(() => {
    if (!connected) return undefined;
    let ignore = false;
    const check = async () => {
      if (running.current || document.visibilityState === 'hidden') return;
      running.current = true;
      try {
        const result = await syncCalendar();
        const imported = result.imported ?? 0;
        const removed = result.removed ?? 0;
        if (!ignore && imported + removed + (result.exportedOrPending ?? 0) > 0) {
          if (imported + removed > 0) {
            setMessage(`구글에서 바뀐 것을 반영했습니다 (가져옴 ${imported}건, 지워짐 ${removed}건)`);
          }
          onSynced();
        }
      } catch (failure) {
        if (!ignore) setMessage(`자동 동기화에 실패했습니다: ${text(failure)}`);
      }
      running.current = false;
    };
    const onReturn = () => void check();
    void check();
    const timer = window.setInterval(onReturn, EVERY_MS);
    window.addEventListener('focus', onReturn);
    document.addEventListener('visibilitychange', onReturn);
    return () => {
      ignore = true;
      window.clearInterval(timer);
      window.removeEventListener('focus', onReturn);
      document.removeEventListener('visibilitychange', onReturn);
    };
  }, [connected, onSynced]);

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
      setMessage(`동기화하지 못했습니다: ${text(failure)}`);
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
