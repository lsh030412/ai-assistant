import { useState } from 'react';

/** AI가 만든 답장 초안. 읽고 복사만 한다. 어디로도 보내지 않는다. */
export default function ReplyDraft({ body }: { body: string }) {
  const [message, setMessage] = useState<string | null>(null);

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(body);
      setMessage('복사했습니다.');
    } catch {
      setMessage('복사하지 못했습니다. 글을 직접 선택해 복사하세요.');
    }
  };

  return (
    <section aria-label="답장 초안">
      <h2>답장 초안</h2>
      <p className="hint">AI가 만든 초안입니다. 자동으로 발송되지 않습니다. 내용을 확인한 뒤 직접 사용하세요.</p>
      <pre className="raw-text">{body}</pre>
      <button type="button" onClick={() => void copy()}>
        복사
      </button>
      {message && <p role="status">{message}</p>}
    </section>
  );
}
