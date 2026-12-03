import { useEffect, useRef } from 'react';

/** 원문. 근거 문장이 주어지면 표시하고 그 위치로 옮긴다. */
export default function RawText({ text, quote }: { text: string; quote: string | null }) {
  const mark = useRef<HTMLElement>(null);
  const start = quote ? text.indexOf(quote) : -1;

  useEffect(() => {
    mark.current?.scrollIntoView?.({ block: 'center' });
  }, [start]);

  return (
    <>
      {quote && start < 0 && <p role="note">근거 문장을 원문에서 찾지 못했습니다. 문서가 바뀌었을 수 있습니다.</p>}
      <pre className="raw-text">
        {quote && start >= 0 ? (
          <>
            {text.slice(0, start)}
            <mark ref={mark}>{quote}</mark>
            {text.slice(start + quote.length)}
          </>
        ) : (
          text
        )}
      </pre>
    </>
  );
}
