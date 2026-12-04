import { useEffect, useState } from 'react';
import { getHealth } from '../api/client';

type State =
  | { kind: 'loading' }
  | { kind: 'ok'; status: string }
  | { kind: 'error'; message: string };

export default function HealthStatus() {
  const [state, setState] = useState<State>({ kind: 'loading' });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let ignore = false;
    getHealth().then(
      ({ status }) => !ignore && setState({ kind: 'ok', status }),
      (error: Error) => !ignore && setState({ kind: 'error', message: error.message }),
    );
    return () => {
      ignore = true;
    };
  }, [attempt]);

  useEffect(() => {
    if (state.kind !== 'error') return;
    const timer = setTimeout(() => setAttempt((n) => n + 1), 10_000);
    return () => clearTimeout(timer);
  }, [state]);

  if (state.kind === 'loading') return <p role="status">서버 상태 확인 중…</p>;
  if (state.kind === 'ok') return <p role="status">서버 상태: {state.status}</p>;
  return (
    <div role="alert">
      <p>서버에 연결하지 못했습니다: {state.message}</p>
      <button
        type="button"
        onClick={() => {
          setState({ kind: 'loading' });
          setAttempt((n) => n + 1);
        }}
      >
        다시 확인
      </button>
    </div>
  );
}
