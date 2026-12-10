import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router';
import { getGmailConnect, getGmailStatus, syncGmail, type IntegrationStatus } from '../api/client';

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

/** Gmail 연동 상태, 연결, 지금 동기화. 메일함은 바꾸지 않고, 보내기는 승인함에서 사람이 누를 때만 한다. */
export default function GmailSettings() {
  const [params] = useSearchParams();
  const returned = params.get('gmail');
  const [status, setStatus] = useState<IntegrationStatus | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let ignore = false;
    getGmailStatus().then(
      (loaded) => {
        if (!ignore) setStatus(loaded);
      },
      (failure: unknown) => {
        if (!ignore) setError(`Gmail 상태를 불러오지 못했습니다: ${text(failure)}`);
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
      window.location.assign((await getGmailConnect()).authUrl);
    } catch (failure) {
      setError(`Gmail 연결을 시작하지 못했습니다: ${text(failure)}`);
      setBusy(false);
    }
  };

  const sync = async () => {
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      const result = await syncGmail();
      setMessage(`새 메일 ${result.fetched}통을 가져왔습니다. 이미 가져온 ${result.skippedDuplicates}통은 건너뛰었습니다.`);
    } catch (failure) {
      setError(`동기화하지 못했습니다: ${text(failure)}`);
    }
    try {
      setStatus(await getGmailStatus());
    } catch {
      // 상태를 못 읽어도 위의 동기화 결과는 남긴다.
    }
    setBusy(false);
  };

  return (
    <section aria-label="Gmail">
      <h2>Gmail</h2>
      {returned === 'connected' && <p role="status">Gmail을 연결했습니다.</p>}
      {returned === 'failed' && <p role="alert">Gmail 연결에 실패했거나 취소했습니다.</p>}
      <p>
        <code>assistant</code> 라벨을 붙인 메일만 읽어 옵니다. 답장은 승인함에서 직접 누를 때만 보내고, 메일함은 바꾸지
        않습니다. 가져온 본문은 분석할 때 클라우드 모델을 쓰면 외부로 전송됩니다.
      </p>
      {status && (
        <>
          <p>
            {status.connected ? `연결됨: ${status.account ?? ''}` : '연결 안 됨'}
            {status.lastSyncAt && ` · 마지막 동기화 ${new Date(status.lastSyncAt).toLocaleString('ko-KR')}`}
          </p>
          {status.message && <p>{status.message}</p>}
          {status.connected && !status.canSend && <p>답장을 보내려면 다시 연결해서 메일 보내기를 허용하세요.</p>}
          <button type="button" disabled={busy} onClick={() => void connect()}>
            {status.connected ? '다시 연결' : 'Gmail 연결'}
          </button>{' '}
          {status.connected && (
            <button type="button" disabled={busy} onClick={() => void sync()}>
              지금 동기화
            </button>
          )}
        </>
      )}
      {message && <p role="status">{message}</p>}
      {error && <p role="alert">{error}</p>}
    </section>
  );
}
