import { useState, type FormEvent } from 'react';
import { Link } from 'react-router';
import { ApiError, askMemory, type AskResponse } from '../api/client';
import './Ask.css';

const STORAGE_KEY = 'ask:last';

type Last = { question: string; result: AskResponse };

/** 원문을 보고 돌아와도 답이 남도록 마지막 질문 하나만 이 탭에 둔다. */
function loadLast(): Last | null {
  try {
    return JSON.parse(sessionStorage.getItem(STORAGE_KEY) ?? 'null') as Last | null;
  } catch {
    return null;
  }
}

function saveLast(last: Last) {
  try {
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify(last));
  } catch {
    // 저장하지 못해도 화면 동작에는 영향이 없다.
  }
}

function errorText(error: unknown): string {
  if (error instanceof ApiError && error.code === 'EMBEDDING_UNAVAILABLE') {
    return `검색 모델을 쓸 수 없습니다. Ollama가 켜져 있는지 확인해 주세요. (${error.message})`;
  }
  return `답을 받지 못했습니다: ${error instanceof Error ? error.message : String(error)}`;
}

/** 업무 기억에 질문한다. 답에는 출처가 붙고, 근거가 없으면 찾지 못했다고 보인다. */
export default function Ask() {
  const [last, setLast] = useState<Last | null>(loadLast);
  const [question, setQuestion] = useState(last?.question ?? '');
  const [asking, setAsking] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    const asked = question.trim();
    if (!asked || asking) return;
    setAsking(true);
    setError(null);
    setLast(null);
    try {
      const next = { question: asked, result: await askMemory(asked) };
      saveLast(next);
      setLast(next);
    } catch (failure) {
      setError(errorText(failure));
    } finally {
      setAsking(false);
    }
  };

  return (
    <>
      <h1>물어보기</h1>
      <form onSubmit={(event) => void submit(event)} className="ask-form">
        <label>
          질문
          <input
            value={question}
            maxLength={500}
            placeholder="예: 가나상사 선물상자 단가를 얼마로 합의했지?"
            onChange={(event) => setQuestion(event.target.value)}
          />
        </label>
        <button type="submit" disabled={asking || !question.trim()}>
          묻기
        </button>
      </form>
      <p className="ask-note">
        질문과 관련된 원문 일부가 답을 만드는 모델에 전달됩니다. 클라우드 모델을 쓰면 외부로 전송됩니다.
      </p>

      {asking && <p role="status">찾는 중… 첫 질문은 문서를 색인하느라 오래 걸릴 수 있습니다.</p>}
      {error && <p role="alert">{error}</p>}

      {last && (
        <section aria-label="답변">
          <h2>{last.question}</h2>
          {last.result.found ? (
            <>
              <p className="ask-answer">{last.result.answer}</p>
              <h3>출처</h3>
              <ul className="ask-citations">
                {last.result.citations.map((citation, index) => (
                  <li key={index}>
                    <Link
                      className="ask-chip"
                      to={`/documents/${citation.documentId}?quote=${encodeURIComponent(citation.snippet)}`}
                    >
                      {citation.title ?? `문서 ${citation.documentId}`}
                    </Link>
                    <blockquote className="ask-snippet">“{citation.snippet}”</blockquote>
                  </li>
                ))}
              </ul>
            </>
          ) : (
            <p className="ask-answer">찾지 못했습니다. 저장된 자료에서 이 질문의 근거를 찾지 못했습니다.</p>
          )}
        </section>
      )}
    </>
  );
}
