import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router';
import { createTask, deleteTask, listTasks, updateTask, type CalendarTask } from '../api/client';

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

/** 할 일 목록: 추가, 완료 표시, 수정, 삭제. */
export default function TaskList() {
  const [tasks, setTasks] = useState<CalendarTask[] | null>(null);
  const [title, setTitle] = useState('');
  const [due, setDue] = useState('');
  const [editing, setEditing] = useState<{ id: number; title: string; due: string } | null>(null);
  const [reload, setReload] = useState(0);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let ignore = false;
    listTasks().then(
      (loaded) => {
        if (!ignore) setTasks(loaded.items);
      },
      (failure: unknown) => {
        if (!ignore) setError(`할 일을 불러오지 못했습니다: ${text(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, [reload]);

  const run = async (action: () => Promise<unknown>) => {
    setError(null);
    try {
      await action();
    } catch (failure) {
      setError(`처리하지 못했습니다: ${text(failure)}`);
    }
    setReload((n) => n + 1);
  };

  const add = (event: FormEvent) => {
    event.preventDefault();
    void run(async () => {
      await createTask({ title, due: due || undefined });
      setTitle('');
      setDue('');
    });
  };

  const change = (task: CalendarTask, changes: Partial<CalendarTask>) =>
    run(() =>
      updateTask(task.id, {
        title: task.title,
        due: task.due ?? undefined,
        done: task.done,
        note: task.note ?? undefined,
        ...changes,
      }),
    );

  return (
    <section aria-label="할 일">
      <h2>할 일</h2>
      <form onSubmit={add} className="task-add">
        <input aria-label="새 할 일" value={title} onChange={(e) => setTitle(e.target.value)} placeholder="새 할 일" />
        <input aria-label="새 할 일 마감" type="date" value={due} onChange={(e) => setDue(e.target.value)} />
        <button type="submit" disabled={!title.trim()}>
          추가
        </button>
      </form>
      {tasks?.length === 0 && <p>할 일이 없습니다.</p>}
      <ul className="task-list">
        {tasks?.map((task) =>
          editing?.id === task.id ? (
            <li key={task.id}>
              <input
                aria-label="할 일 제목"
                value={editing.title}
                onChange={(e) => setEditing({ ...editing, title: e.target.value })}
              />
              <input
                aria-label="할 일 마감"
                type="date"
                value={editing.due}
                onChange={(e) => setEditing({ ...editing, due: e.target.value })}
              />
              <button
                type="button"
                disabled={!editing.title.trim()}
                onClick={() => {
                  setEditing(null);
                  void change(task, { title: editing.title, due: editing.due || undefined });
                }}
              >
                저장
              </button>
              <button type="button" onClick={() => setEditing(null)}>
                취소
              </button>
            </li>
          ) : (
            <li key={task.id}>
              <label className={task.done ? 'task-done' : undefined}>
                <input type="checkbox" checked={task.done ?? false} onChange={(e) => void change(task, { done: e.target.checked })} />
                {task.title}
              </label>
              {task.due && <span className="hint"> 마감 {task.due}</span>}
              {task.origin === 'ai' && <span className="badge">AI 추출</span>}
              {task.sourceDocumentId != null && (
                <Link to={`/documents/${task.sourceDocumentId}`} title={task.evidence ?? undefined}>
                  근거
                </Link>
              )}{' '}
              <button type="button" onClick={() => setEditing({ id: task.id, title: task.title, due: task.due ?? '' })}>
                수정
              </button>
              <button type="button" aria-label={`${task.title} 삭제`} onClick={() => void run(() => deleteTask(task.id))}>
                삭제
              </button>
            </li>
          ),
        )}
      </ul>
      {error && <p role="alert">{error}</p>}
    </section>
  );
}
