import type { CalendarEvent, Receipt } from '../api/client';
import { covers } from './calendarDates';

/** 그 달("2026-12")에 등록한 경비. 날짜는 영수증에 적힌 날짜 기준이다. */
export function monthExpense(receipts: Receipt[], month: string) {
  const registered = receipts.filter((receipt) => receipt.status === 'REGISTERED' && receipt.date?.startsWith(month));
  return { total: registered.reduce((sum, receipt) => sum + (receipt.total ?? 0), 0), count: registered.length };
}

/** 그 날짜의 일정. 아직 승인하지 않았거나 거절한 것은 뺀다. */
export function todaysEvents(events: CalendarEvent[], day: string) {
  return events
    .filter((event) => event.approvalStatus !== 'PENDING' && event.approvalStatus !== 'REJECTED' && covers(event, day))
    .sort((a, b) => a.start.localeCompare(b.start));
}
