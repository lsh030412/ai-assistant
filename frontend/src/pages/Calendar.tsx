import { useCallback, useEffect, useState, type ChangeEvent } from 'react';
import { icsExportUrl, importIcs, listEvents, type CalendarEvent } from '../api/client';
import { addMonths, covers, dayOf, monthGrid, ORIGIN_BADGE, timeLabel, today } from './calendarDates';
import EventForm from './EventForm';
import TaskList from './TaskList';
import { ChevronLeftIcon, ChevronRightIcon } from 'lucide-react';
import './Inbox.css';
import './DocumentDetail.css';
import './Calendar.css';

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'];

function Badges({ event }: { event: CalendarEvent }) {
  return (
    <>
      {event.shared && <span className="badge">공유</span>}
      {ORIGIN_BADGE[event.origin] && <span className="badge">{ORIGIN_BADGE[event.origin]}</span>}
      {event.conflicts && event.conflicts.length > 0 && <span className="badge badge-check">겹침</span>}
    </>
  );
}

/** 일정(월간·목록)과 할 일. 한 달력에 내 일정과 모두가 보는 공유 일정을 색으로 나눠 보여 준다. */
export default function Calendar() {
  const [events, setEvents] = useState<CalendarEvent[] | null>(null);
  const [month, setMonth] = useState(() => today().slice(0, 7));
  const [view, setView] = useState<'month' | 'list'>('month');
  const [form, setForm] = useState<{ event: CalendarEvent | null; day: string; key: number } | null>(null);
  const [reload, setReload] = useState(0);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let ignore = false;
    listEvents().then(
      (loaded) => {
        if (ignore) return;
        setEvents(loaded.items);
        setError(null);
      },
      (failure: unknown) => {
        if (!ignore) setError(`일정을 불러오지 못했습니다: ${text(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, [reload]);

  const refresh = useCallback(() => setReload((n) => n + 1), []);
  const open = (event: CalendarEvent | null, day: string) => {
    setMessage(null);
    setForm((current) => ({ event, day, key: (current?.key ?? 0) + 1 }));
  };

  const saved = (event: CalendarEvent | null) => {
    setForm(null);
    const overlaps = event?.conflicts?.length ?? 0;
    setMessage(overlaps > 0 ? `저장했습니다. 겹치는 일정이 ${overlaps}건 있습니다.` : null);
    if (event) setMonth(dayOf(event.start).slice(0, 7));
    refresh();
  };

  const upload = async (change: ChangeEvent<HTMLInputElement>) => {
    const input = change.target;
    const file = input.files?.[0];
    if (!file) return;
    setMessage(null);
    setError(null);
    try {
      const result = await importIcs(file);
      setMessage(
        `가져옴 ${result.imported ?? 0}건, 이미 있음 ${result.skippedDuplicates ?? 0}건, 건너뜀 ${result.skipped ?? 0}건`,
      );
      refresh();
    } catch (failure) {
      setError(`가져오지 못했습니다: ${text(failure)}`);
    }
    input.value = '';
  };

  const all = events ?? [];
  const listed = all.filter((e) => dayOf(e.end ?? e.start) >= `${month}-01` && dayOf(e.start) <= `${month}-31`);
  const [year, monthNumber] = month.split('-');

  return (
    <div className="detail">
      <h1>일정</h1>
      <div className="calendar-bar">
        <button type="button" aria-label="이전 달" onClick={() => setMonth(addMonths(month, -1))}>
          <ChevronLeftIcon size={18} aria-hidden="true" />
        </button>
        <strong className="calendar-month">
          {year}년 {Number(monthNumber)}월
        </strong>
        <button type="button" aria-label="다음 달" onClick={() => setMonth(addMonths(month, 1))}>
          <ChevronRightIcon size={18} aria-hidden="true" />
        </button>
        <button type="button" onClick={() => setMonth(today().slice(0, 7))}>
          오늘
        </button>
        <span role="group" aria-label="보기" className="segment">
          <button type="button" aria-pressed={view === 'month'} onClick={() => setView('month')}>
            월간
          </button>
          <button type="button" aria-pressed={view === 'list'} onClick={() => setView('list')}>
            목록
          </button>
        </span>
        <button type="button" className="btn-primary calendar-add" onClick={() => open(null, today())}>
          일정 추가
        </button>
      </div>
      {error && (
        <div role="alert">
          <p>{error}</p>
          <button type="button" onClick={refresh}>
            다시 불러오기
          </button>
        </div>
      )}
      {message && <p role="status">{message}</p>}
      {!events && !error && <p role="status">일정을 불러오는 중…</p>}

      {form && (
        <EventForm key={form.key} event={form.event} day={form.day} all={all} onSaved={saved} onClose={() => setForm(null)} />
      )}

      {events && view === 'month' && (
        <section aria-label="월간 달력">
        <p className="legend hint">
          <span className="dot dot-mine" /> 내 일정 <span className="dot dot-shared" /> 공유 일정
        </p>
        <table className="month">
          <thead>
            <tr>
              {WEEKDAYS.map((name) => (
                <th key={name}>{name}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {monthGrid(month).map((week) => (
              <tr key={week[0]}>
                {week.map((day) => (
                  <td key={day} className={day.startsWith(month) ? undefined : 'other-month'} onClick={() => open(null, day)}>
                    <button type="button" className={day === today() ? 'day today' : 'day'} aria-label={`${day}에 일정 추가`}>
                      {Number(day.slice(8))}
                    </button>
                    {all
                      .filter((event) => covers(event, day))
                      .map((event) => (
                        <button
                          type="button"
                          key={event.id}
                          className={event.shared ? 'chip chip-shared' : 'chip'}
                          title={event.title}
                          onClick={(click) => {
                            click.stopPropagation();
                            open(event, day);
                          }}
                        >
                          <span className="chip-text">
                            {event.allDay ? event.title : `${event.start.slice(11, 16)} ${event.title}`}
                          </span>
                          <Badges event={event} />
                        </button>
                      ))}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
        </section>
      )}

      {events && view === 'list' && (
        <section aria-label="일정 목록">
          {listed.length === 0 && <p>이 달의 일정이 없습니다.</p>}
          <ul className="event-list">
            {listed.map((event) => (
              <li key={event.id}>
                {dayOf(event.start)} {timeLabel(event)} · {event.title}
                {event.location && <span className="hint"> @{event.location}</span>}
                <Badges event={event} />
                <button type="button" aria-label={`${event.title} 열기`} onClick={() => open(event, dayOf(event.start))}>
                  열기
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}

      <TaskList />

      <section aria-label=".ics">
        <h2>.ics 파일</h2>
        <p>
          <a href={icsExportUrl()}>일정 내보내기</a>
        </p>
        <label>
          .ics 가져오기 <input type="file" accept=".ics,text/calendar" onChange={(change) => void upload(change)} />
        </label>
      </section>
    </div>
  );
}
