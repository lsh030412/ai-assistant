import { useEffect, useState, type FormEvent } from 'react';
import { addUser, listUsers, type User } from '../api/client';
import { useSession } from '../session';
import './Messenger.css';

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

/** 직원 계정. 관리자에게만 보인다. */
export default function UserSettings() {
  const { user } = useSession();
  const [users, setUsers] = useState<User[]>([]);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const admin = user?.admin === true;

  useEffect(() => {
    if (!admin) return;
    let ignore = false;
    listUsers().then(
      ({ items }) => !ignore && setUsers(items),
      (failure: unknown) => !ignore && setError(text(failure)),
    );
    return () => {
      ignore = true;
    };
  }, [admin, message]);

  if (!admin) return null;

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    const value = (name: string) => String(data.get(name) ?? '');
    setMessage(null);
    setError(null);
    try {
      const created = await addUser({ loginId: value('loginId'), name: value('name'), password: value('password') });
      form.reset();
      setMessage(`${created.name} 계정을 만들었습니다.`);
    } catch (failure) {
      setError(text(failure));
    }
  };

  return (
    <section aria-label="직원 계정">
      <h2>직원 계정</h2>
      <ul>
        {users.map((u) => (
          <li key={u.id}>
            {u.name} ({u.loginId}){u.admin && ' · 관리자'}
          </li>
        ))}
      </ul>
      <form className="user-add" onSubmit={(event) => void submit(event)}>
        <input name="loginId" placeholder="아이디" aria-label="새 직원 아이디" required />
        <input name="name" placeholder="이름" aria-label="새 직원 이름" required />
        <input name="password" type="password" placeholder="비밀번호 8자 이상" aria-label="새 직원 비밀번호" autoComplete="new-password" required minLength={8} />
        <button type="submit">추가</button>
      </form>
      {message && <p role="status">{message}</p>}
      {error && <p role="alert">{error}</p>}
    </section>
  );
}
