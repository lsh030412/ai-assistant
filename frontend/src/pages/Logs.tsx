import { useEffect, useState } from 'react';
import { listLlmLogs, type LlmCallLog } from '../api/client';
import './Inbox.css';
import './DocumentDetail.css';

const PURPOSE: Record<LlmCallLog['purpose'], string> = {
  understanding: '문서 이해',
  'category-check': '분류 재확인',
  ask: '업무 기억 질문',
  plan: '계획',
  draft: '답장 초안',
  briefing: '브리핑',
  style: '말투 규칙',
  ocr: '이미지 글자 읽기',
};

const when = (iso: string) => new Date(iso).toLocaleString('ko-KR', { timeZone: 'Asia/Seoul' });

/** 모델·OCR 호출 기록. 보내거나 받은 내용은 저장하지 않는다. */
export default function Logs() {
  const [logs, setLogs] = useState<{ items: LlmCallLog[]; total: number } | null>(null);
  const [reload, setReload] = useState(0);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let ignore = false;
    listLlmLogs().then(
      (loaded) => {
        if (ignore) return;
        setLogs(loaded);
        setError(null);
      },
      (failure: unknown) => {
        if (!ignore) setError(`로그를 불러오지 못했습니다: ${failure instanceof Error ? failure.message : String(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, [reload]);

  return (
    <div className="detail">
      <h1>전송 로그</h1>
      <p className="hint">호출마다 한 줄씩 남깁니다. 보내거나 받은 내용은 저장하지 않습니다.</p>
      <button type="button" onClick={() => setReload((n) => n + 1)}>
        새로 고침
      </button>
      {error && <p role="alert">{error}</p>}
      {logs && (
        <p>
          전체 {logs.total}건{logs.total > logs.items.length && ` (최근 ${logs.items.length}건 표시)`}
        </p>
      )}
      {logs && logs.items.length > 0 && (
        <table>
          <thead>
            <tr>
              <th>시각</th>
              <th>간 곳</th>
              <th>모델</th>
              <th>용도</th>
              <th>가림</th>
              <th>결과</th>
            </tr>
          </thead>
          <tbody>
            {logs.items.map((log) => (
              <tr key={log.id}>
                <td>{when(log.at)}</td>
                <td>{log.model === 'cloud' ? '외부' : '이 컴퓨터'}</td>
                <td>{log.modelName}</td>
                <td>{PURPOSE[log.purpose]}</td>
                <td>{log.masked ? `${log.maskedCount}개` : '없음'}</td>
                <td>{log.success ? '성공' : '실패'}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}
