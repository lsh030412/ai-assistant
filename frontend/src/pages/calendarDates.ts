import type { CalendarEvent } from '../api/client';

/** 서버 시각은 +09:00이므로 앞 10자가 한국 날짜다. */
export const dayOf = (iso: string) => iso.slice(0, 10);

export const today = () => new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' });

const utc = (day: string) => new Date(`${day}T00:00:00Z`);

export const addDays = (day: string, count: number) => {
  const date = utc(day);
  date.setUTCDate(date.getUTCDate() + count);
  return date.toISOString().slice(0, 10);
};

/** "2026-12"에서 count달 옮긴 달 */
export const addMonths = (month: string, count: number) => {
  const date = utc(`${month}-01`);
  date.setUTCMonth(date.getUTCMonth() + count);
  return date.toISOString().slice(0, 7);
};

/** 그 달을 덮는 주 단위 날짜(일요일 시작) */
export function monthGrid(month: string): string[][] {
  const first = `${month}-01`;
  let day = addDays(first, -utc(first).getUTCDay());
  const weeks: string[][] = [];
  do {
    const week = Array.from({ length: 7 }, (_, i) => addDays(day, i));
    weeks.push(week);
    day = addDays(day, 7);
  } while (day.startsWith(month));
  return weeks;
}

/** 일정이 그 날짜에 걸치는지 */
export const covers = (event: CalendarEvent, day: string) =>
  dayOf(event.start) <= day && day <= dayOf(event.end ?? event.start);

export const timeLabel = (event: CalendarEvent) =>
  event.allDay ? '종일' : `${event.start.slice(11, 16)}${event.end ? `–${event.end.slice(11, 16)}` : ''}`;

/** 서버가 돌려주는 +09:00 시각에서 입력 칸에 넣을 부분만 */
export const inputValue = (iso: string | null | undefined, allDay: boolean) =>
  iso ? iso.slice(0, allDay ? 10 : 16) : '';

export const toIso = (value: string, allDay: boolean) => `${value}${allDay ? 'T00:00:00' : ':00'}+09:00`;

export const ORIGIN_BADGE: Partial<Record<string, string>> = { ai: 'AI 추출', google: '구글' };

export const SYNC_LABEL = {
  LOCAL_ONLY: '앱에만 있음',
  PENDING_EXPORT: '구글 반영 대기',
  SYNCED: '구글에 반영됨',
  IMPORTED: '구글에서 가져옴',
} as const;
