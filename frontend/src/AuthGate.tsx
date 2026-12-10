import { useCallback, useEffect, useState, type FormEvent } from 'react';
import App from './App';
import { getAuthStatus, login, logout, setupAccount, type AuthStatus } from './api/client';
import { SessionContext } from './session';
import './pages/Messenger.css';

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

/** 로그인해야 앱이 보인다. 계정이 하나도 없으면 첫 계정(관리자)을 만든다. */
export default function AuthGate() {
  const [status, setStatus] = useState<AuthStatus | null>(null);
  const [error, setError] = useState<string | null>(null);

  const refresh = useCallback(
    () => getAuthStatus().then(setStatus, (failure: unknown) => setError(`서버에 연결하지 못했습니다: ${text(failure)}`)),
    [],
  );

  useEffect(() => {
    void refresh();
    const expired = () => void refresh();
    window.addEventListener('auth-expired', expired);
    return () => window.removeEventListener('auth-expired', expired);
  }, [refresh]);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const value = (name: string) => String(form.get(name) ?? '');
    setError(null);
    try {
      if (status?.setupNeeded) {
        await setupAccount({ loginId: value('loginId'), name: value('name'), password: value('password') });
      } else {
        await login(value('loginId'), value('password'));
      }
      await refresh();
    } catch (failure) {
      setError(text(failure));
    }
  };

  if (!status) return error ? <p role="alert">{error}</p> : <p role="status">불러오는 중…</p>;

  if (status.required && !status.user) {
    return (
      <main className="login">
        <h1>{status.setupNeeded ? '첫 계정 만들기' : '로그인'}</h1>
        {status.setupNeeded && <p>처음 만드는 계정이 관리자입니다. 직원 계정은 설정에서 추가합니다.</p>}
        <form onSubmit={(event) => void submit(event)}>
          <label>
            아이디
            <input name="loginId" autoComplete="username" required />
          </label>
          {status.setupNeeded && (
            <label>
              이름
              <input name="name" required />
            </label>
          )}
          <label>
            비밀번호
            <input name="password" type="password" autoComplete="current-password" required minLength={8} />
          </label>
          <button type="submit">{status.setupNeeded ? '만들기' : '로그인'}</button>
        </form>
        {error && <p role="alert">{error}</p>}
      </main>
    );
  }

  const signOut = () => void logout().then(refresh);
  return (
    <SessionContext.Provider value={{ user: status.user ?? null, signOut }}>
      <App />
    </SessionContext.Provider>
  );
}
