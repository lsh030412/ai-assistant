import { useState, type FormEvent } from 'react';
import { Link } from 'react-router';
import { createEvent, deleteEvent, updateEvent, type CalendarEvent } from '../api/client';
import { inputValue, ORIGIN_BADGE, SYNC_LABEL, timeLabel, dayOf, toIso } from './calendarDates';

type Props = {
  /** 고칠 일정. 없으면 새로 만든다. */
  event: CalendarEvent | null;
  /** 새 일정의 기본 날짜 */
  day: string;
  all: CalendarEvent[];
  onSaved: (saved: CalendarEvent | null) => void;
  onClose: () => void;
};

/** 일정 추가·수정·삭제. 구글에서 가져온 일정은 보기만 한다. */
export default function EventForm({ event, day, all, onSaved, onClose }: Props) {
  const [title, setTitle] = useState(event?.title ?? '');
  const [allDay, setAllDay] = useState(event?.allDay ?? false);
  const [start, setStart] = useState(event ? inputValue(event.start, event.allDay ?? false) : `${day}T09:00`);
  const [end, setEnd] = useState(inputValue(event?.end, event?.allDay ?? false));
  const [location, setLocation] = useState(event?.location ?? '');
  const [note, setNote] = useState(event?.note ?? '');
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const readOnly = event?.origin === 'google';
  const conflicts = all.filter((other) => event?.conflicts?.includes(other.id));

  const toggleAllDay = (checked: boolean) => {
    setAllDay(checked);
    setStart((value) => (checked ? value.slice(0, 10) : `${value}T09:00`));
    setEnd((value) => (checked ? value.slice(0, 10) : ''));
  };

  const run = async (action: () => Promise<CalendarEvent | null>) => {
    setBusy(true);
    setError(null);
    try {
      onSaved(await action());
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure));
      setBusy(false);
    }
  };

  const submit = (submitted: FormEvent) => {
    submitted.preventDefault();
    const input = {
      title,
      start: toIso(start, allDay),
      end: end ? toIso(end, allDay) : undefined,
      allDay,
      location: location || undefined,
      note: note || undefined,
    };
    void run(() => (event ? updateEvent(event.id, input) : createEvent(input)));
  };

  return (
    <section aria-label={event ? '일정 수정' : '일정 추가'} className="event-form">
      <h2>{event ? event.title : '새 일정'}</h2>
      {event && (
        <p className="hint">
          {ORIGIN_BADGE[event.origin] && <span className="badge">{ORIGIN_BADGE[event.origin]}</span>}{' '}
          {event.syncState && SYNC_LABEL[event.syncState]}
          {event.sourceDocumentId != null && (
            <>
              {' · '}
              <Link to={`/documents/${event.sourceDocumentId}`}>원문 문서 보기</Link>
            </>
          )}
        </p>
      )}
      {event?.evidence && <blockquote className="evidence">근거: “{event.evidence}”</blockquote>}
      {conflicts.length > 0 && (
        <p role="alert">
          시간이 겹칩니다: {conflicts.map((c) => `${c.title} (${dayOf(c.start)} ${timeLabel(c)})`).join(', ')}
        </p>
      )}
      {readOnly && <p>구글에서 가져온 일정은 구글 캘린더에서 고쳐 주세요.</p>}
      <form onSubmit={submit} className="approval-fields">
        <label>
          제목
          <input value={title} required disabled={readOnly} onChange={(e) => setTitle(e.target.value)} />
        </label>
        <label>
          <input type="checkbox" checked={allDay} disabled={readOnly} onChange={(e) => toggleAllDay(e.target.checked)} />
          종일
        </label>
        <label>
          시작
          <input
            type={allDay ? 'date' : 'datetime-local'}
            value={start}
            required
            disabled={readOnly}
            onChange={(e) => setStart(e.target.value)}
          />
        </label>
        <label>
          끝
          <input
            type={allDay ? 'date' : 'datetime-local'}
            value={end}
            disabled={readOnly}
            onChange={(e) => setEnd(e.target.value)}
          />
        </label>
        <label>
          장소
          <input value={location} disabled={readOnly} onChange={(e) => setLocation(e.target.value)} />
        </label>
        <label>
          메모
          <textarea rows={2} value={note} disabled={readOnly} onChange={(e) => setNote(e.target.value)} />
        </label>
        <p>
          {!readOnly && (
            <button type="submit" disabled={busy || !title.trim()}>
              저장
            </button>
          )}{' '}
          {event && !readOnly && !confirming && (
            <button type="button" disabled={busy} onClick={() => setConfirming(true)}>
              삭제
            </button>
          )}
          {event && confirming && (
            <button
              type="button"
              disabled={busy}
              onClick={() =>
                void run(async () => {
                  await deleteEvent(event.id);
                  return null;
                })
              }
            >
              정말 삭제
            </button>
          )}{' '}
          <button type="button" onClick={onClose}>
            닫기
          </button>
        </p>
      </form>
      {error && <p role="alert">{error}</p>}
    </section>
  );
}
