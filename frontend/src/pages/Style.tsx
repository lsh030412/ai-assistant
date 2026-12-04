import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { deleteStyleRule, listStyleRules, updateStyleRule, type StyleRule } from '../api/client';
import './Inbox.css';
import './DocumentDetail.css';
import './Style.css';

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

type Run = (action: () => Promise<unknown>) => void;

function Rule({ rule, busy, run }: { rule: StyleRule; busy: boolean; run: Run }) {
  const [draft, setDraft] = useState(rule.text);
  const changed = draft.trim() !== rule.text;

  return (
    <li className="card rule">
      <p>
        <span className={rule.active ? 'chip chip-green' : 'chip'}>{rule.active ? '켜짐' : '꺼짐'}</span>{' '}
        <span className="badge">{rule.scope ?? '모든 거래처'}</span>
      </p>
      <p>
        <input
          aria-label={`규칙 ${rule.id} 내용`}
          value={draft}
          maxLength={200}
          className="rule-input"
          onChange={(event) => setDraft(event.target.value)}
        />{' '}
        {changed && (
          <button type="button" disabled={busy || !draft.trim()} onClick={() => run(() => updateStyleRule(rule.id, { text: draft }))}>
            내용 저장
          </button>
        )}
      </p>
      {rule.evidence && (
        <p className="hint">
          근거: “{rule.evidence}”{' '}
          {rule.sourceDocumentId && <Link to={`/documents/${rule.sourceDocumentId}`}>원문</Link>}
        </p>
      )}
      <p>
        <button type="button" disabled={busy} onClick={() => run(() => updateStyleRule(rule.id, { active: !rule.active }))}>
          {rule.active ? '끄기' : '켜기'}
        </button>{' '}
        <button
          type="button"
          disabled={busy}
          onClick={() => {
            if (window.confirm(`이 규칙을 지울까요?\n${rule.text}`)) run(() => deleteStyleRule(rule.id));
          }}
        >
          삭제
        </button>
      </p>
    </li>
  );
}

/** 초안을 고친 것에서 배운 말투 규칙. 켜야 다음 초안에 쓰인다. */
export default function Style() {
  const [rules, setRules] = useState<StyleRule[] | null>(null);
  const [reload, setReload] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let ignore = false;
    listStyleRules().then(
      (loaded) => {
        if (!ignore) setRules(loaded.items);
      },
      (failure: unknown) => {
        if (!ignore) setError(`말투 규칙을 불러오지 못했습니다: ${text(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, [reload]);

  const run: Run = (action) => {
    setBusy(true);
    setError(null);
    action()
      .then(
        () => setReload((n) => n + 1),
        (failure: unknown) => setError(text(failure)),
      )
      .finally(() => setBusy(false));
  };

  return (
    <div className="detail">
      <h1>말투</h1>
      <p className="hint">
        답장 초안을 <strong>고쳐서 승인</strong>하면 잠시 뒤 여기에 규칙이 생깁니다. AI가 뽑은 것이라 꺼진 상태로
        생기며, <strong>켜면</strong> 그다음에 올리는 메일의 초안부터 반영됩니다.
      </p>
      <button type="button" disabled={busy} onClick={() => setReload((n) => n + 1)}>
        새로 고침
      </button>
      {error && <p role="alert">{error}</p>}
      {rules?.length === 0 && <p className="card empty">아직 배운 규칙이 없습니다.</p>}
      <ul className="rule-list">
        {rules?.map((rule) => (
          // 내용을 저장하면 입력칸도 새 값으로 다시 만든다.
          <Rule key={`${rule.id}:${rule.text}`} rule={rule} busy={busy} run={run} />
        ))}
      </ul>
    </div>
  );
}
