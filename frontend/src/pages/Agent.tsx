import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router';
import { createPlan, executePlan, getPlan, type Plan, type PlanStep } from '../api/client';
import { dayOf, timeLabel } from './calendarDates';
import './Agent.css';

const STORAGE_KEY = 'agent:planId';
const POLL_MS = 1500;

const TOOL_LABEL: Record<PlanStep['tool'], string> = {
  searchMemory: '자료에서 찾기',
  listUnansweredMails: '답장 필요한 메일 모으기',
  createTask: '할 일 만들기',
  createDraft: '답장 초안 만들기',
  listEvents: '일정 보기',
  createEvent: '일정 만들기',
  updateEvent: '일정 바꾸기',
  findFreeSlots: '빈 시간 찾기',
};

const STEP_STATUS: Record<PlanStep['status'], string> = {
  PENDING: '대기',
  RUNNING: '실행 중',
  DONE: '완료',
  FAILED: '실패',
  SKIPPED: '건너뜀',
};

const PLAN_STATUS: Record<Plan['status'], string> = {
  PLANNED: '승인 대기',
  RUNNING: '실행 중',
  DONE: '완료',
  FAILED: '실패',
};

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

/** 원문이나 승인함을 보고 돌아와도 계획이 남도록 번호만 이 탭에 둔다. */
function storedId(): number | null {
  try {
    return Number(sessionStorage.getItem(STORAGE_KEY)) || null;
  } catch {
    return null;
  }
}

function storeId(id: number) {
  try {
    sessionStorage.setItem(STORAGE_KEY, String(id));
  } catch {
    // 저장하지 못해도 화면 동작에는 영향이 없다.
  }
}

/** 단계에 넘기는 값. 승인하기 전에 무엇을 할지 보인다. */
function argsText(step: PlanStep): string {
  const args = (step.args ?? {}) as Record<string, unknown>;
  const parts: string[] = [];
  if (typeof args.question === 'string') parts.push(`질문: ${args.question}`);
  if (typeof args.title === 'string') parts.push(`제목: ${args.title}`);
  if (typeof args.due === 'string') parts.push(`마감: ${args.due}`);
  if (typeof args.fromStep === 'number') parts.push(`대상: ${args.fromStep}단계의 문서`);
  if (typeof args.documentId === 'number') parts.push(`대상: 문서 ${args.documentId}`);
  if (typeof args.titleContains === 'string') parts.push(`찾을 일정: ${args.titleContains}`);
  if (typeof args.date === 'string') parts.push(`날짜: ${args.date}`);
  const when = (value: string) => value.slice(0, args.allDay === true ? 10 : 16).replace('T', ' ');
  if (typeof args.start === 'string') parts.push(`시작: ${when(args.start)}`);
  if (typeof args.end === 'string') parts.push(`끝: ${when(args.end)}`);
  if (typeof args.location === 'string') parts.push(`장소: ${args.location}`);
  if (typeof args.from === 'string') parts.push(`기간: ${args.from}부터`);
  if (typeof args.to === 'string') parts.push(`${args.to}까지`);
  if (typeof args.minutes === 'number') parts.push(`길이: ${args.minutes}분`);
  return parts.join(' · ');
}

function StepResult({ step }: { step: PlanStep }) {
  const result = step.result;
  if (!result) return null;
  return (
    <div className="agent-result">
      <p>{result.summary}</p>
      {result.answer && <p className="agent-answer">{result.answer}</p>}
      {result.documents && result.documents.length > 0 && (
        <ul>
          {result.documents.map((document) => (
            <li key={document.id}>
              <Link to={`/documents/${document.id}`}>{document.title}</Link>
              {document.note && <span className="agent-muted"> — {document.note}</span>}
            </li>
          ))}
        </ul>
      )}
      {result.events && result.events.length > 0 && (
        <ul>
          {result.events.map((event) => (
            <li key={event.id}>
              {dayOf(event.start)} {timeLabel(event)} · {event.title}
            </li>
          ))}
        </ul>
      )}
      {result.slots && result.slots.length > 0 && (
        <ul>
          {result.slots.map((slot) => (
            <li key={slot.start}>
              {dayOf(slot.start)} {slot.start.slice(11, 16)}–{slot.end.slice(11, 16)}
            </li>
          ))}
        </ul>
      )}
      {result.task && (
        <p>
          할 일: {result.task.title}
          {result.task.due && ` (마감 ${result.task.due})`}
        </p>
      )}
    </div>
  );
}

/** 명령 → 계획 확인 → 승인 → 단계별 결과. 승인하기 전에는 아무것도 실행하지 않는다. */
export default function Agent() {
  const [command, setCommand] = useState('');
  const [plan, setPlan] = useState<Plan | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const id = storedId();
    if (!id) return;
    let ignore = false;
    getPlan(id).then(
      (loaded) => {
        if (!ignore) setPlan((current) => current ?? loaded);
      },
      () => {
        // 지워진 계획이면 빈 화면에서 시작한다.
      },
    );
    return () => {
      ignore = true;
    };
  }, []);

  // 실행 중이면 끝날 때까지 다시 읽는다. plan이 바뀔 때마다 다음 한 번을 예약한다.
  useEffect(() => {
    if (plan?.status !== 'RUNNING') return;
    let ignore = false;
    const timer = setTimeout(() => {
      getPlan(plan.id).then(
        (loaded) => {
          if (ignore) return;
          setError(null);
          setPlan(loaded);
        },
        (failure: unknown) => {
          if (ignore) return;
          setError(`진행 상태를 읽지 못했습니다: ${text(failure)}`);
          setPlan({ ...plan });
        },
      );
    }, POLL_MS);
    return () => {
      ignore = true;
      clearTimeout(timer);
    };
  }, [plan]);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    const asked = command.trim();
    if (!asked || busy) return;
    setBusy(true);
    setError(null);
    setPlan(null);
    try {
      const next = await createPlan(asked);
      storeId(next.id);
      setPlan(next);
    } catch (failure) {
      setError(`계획을 만들지 못했습니다: ${text(failure)}`);
    } finally {
      setBusy(false);
    }
  };

  const approve = async (id: number) => {
    setBusy(true);
    setError(null);
    try {
      setPlan(await executePlan(id));
    } catch (failure) {
      setError(`실행하지 못했습니다: ${text(failure)}`);
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <h1>일 맡기기</h1>
      <form onSubmit={(event) => void submit(event)} className="agent-form">
        <label>
          명령
          <input
            value={command}
            maxLength={500}
            placeholder="예: 미답장 메일 정리해서 초안 만들어 줘"
            onChange={(event) => setCommand(event.target.value)}
          />
        </label>
        <button type="submit" disabled={busy || !command.trim()}>
          계획 만들기
        </button>
      </form>
      <p className="agent-muted">
        승인하기 전에는 아무것도 실행하지 않습니다. 초안은 승인함에 올라가며 직접 누르기 전에는 보내지 않습니다. 클라우드 모델을 쓰면
        명령과 실행에 필요한 원문 일부가 외부로 전송됩니다.
      </p>

      {busy && !plan && <p role="status">계획을 만드는 중…</p>}
      {error && <p role="alert">{error}</p>}

      {plan && (
        <section aria-label="계획">
          <h2>{plan.command}</h2>
          {plan.steps.length === 0 ? (
            <p>{plan.message ?? '실행할 단계가 없습니다.'}</p>
          ) : (
            <>
              <p role="status">상태: {PLAN_STATUS[plan.status]}</p>
              <ol className="agent-steps">
                {plan.steps.map((step) => (
                  <li key={step.no}>
                    <strong>{TOOL_LABEL[step.tool]}</strong>
                    <span className={`agent-badge agent-${step.status.toLowerCase()}`}>{STEP_STATUS[step.status]}</span>
                    {argsText(step) && <p className="agent-muted">{argsText(step)}</p>}
                    <StepResult step={step} />
                    {step.error && <p className="agent-error">{step.error}</p>}
                  </li>
                ))}
              </ol>
              {plan.status === 'PLANNED' &&
                plan.steps.some((step) => step.tool === 'createEvent' || step.tool === 'updateEvent') && (
                  <p>날짜를 확인해 주세요. 구글 캘린더가 연결돼 있으면 실행할 때 구글에도 반영됩니다.</p>
                )}
              {plan.status === 'PLANNED' && (
                <button type="button" disabled={busy} onClick={() => void approve(plan.id)}>
                  승인하고 실행
                </button>
              )}
              {plan.status !== 'PLANNED' && plan.steps.some((step) => step.tool === 'createDraft') && (
                <p>
                  <Link to="/approvals">승인함에서 초안 확인</Link>
                </p>
              )}
            </>
          )}
          {plan.status !== 'PLANNED' &&
            plan.steps.some((step) => step.tool === 'createEvent' || step.tool === 'updateEvent') && (
              <p>
                <Link to="/calendar">캘린더에서 확인</Link>
              </p>
            )}
        </section>
      )}
    </>
  );
}
