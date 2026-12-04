import { useEffect, useState } from 'react';
import { RefreshCwIcon } from 'lucide-react';
import { listLlmLogs, type LlmCallLog } from '../api/client';
import './Logs.css';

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

const when = (iso: string) => new Date(iso).toLocaleString('ko-KR', {
    month: 'numeric',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    timeZone: 'Asia/Seoul',
  });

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

  const items = logs?.items ?? [];
  const stats = [
    { name: '외부로 보냄', value: items.filter((log) => log.model === 'cloud').length },
    { name: '여기서 처리', value: items.filter((log) => log.model !== 'cloud').length },
    { name: '실패한 호출', value: items.filter((log) => !log.success).length },
  ];

  return (
    <div className="logs">
      <div className="page-head">
        <div>
          <h1>전송 로그</h1>
          <p className="hint">호출마다 한 줄씩 남겨요. 보내거나 받은 내용은 저장하지 않아요.</p>
        </div>
        <button type="button" onClick={() => setReload((n) => n + 1)}>
          <RefreshCwIcon size={16} aria-hidden="true" /> 새로 고침
        </button>
      </div>
      {error && <p role="alert">{error}</p>}
      {!logs && !error && <p role="status">로그를 불러오는 중…</p>}
      {logs && (
        <>
          <div className="log-stats">
            {stats.map((stat) => (
              <div key={stat.name} className="card">
                <span className="hint">{stat.name}</span>
                <strong>{stat.value}건</strong>
              </div>
            ))}
          </div>
          <section aria-label="호출 기록">
            <p className="hint">
              전체 {logs.total}건{logs.total > logs.items.length && ` (최근 ${logs.items.length}건 표시)`}
            </p>
            {items.length === 0 && <p className="empty">아직 호출한 기록이 없어요.</p>}
            {items.length > 0 && (
              <div className="table-scroll">
                <table>
                  <thead>
                    <tr>
                      <th>시각</th>
                      <th>간 곳</th>
                      <th>용도</th>
                      <th>모델</th>
                      <th>가림</th>
                      <th>결과</th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((log) => (
                      <tr key={log.id}>
                        <td className="nowrap">{when(log.at)}</td>
                        <td>
                          <span className={log.model === 'cloud' ? 'chip chip-amber' : 'chip chip-green'}>
                            {log.model === 'cloud' ? '외부' : '이 컴퓨터'}
                          </span>
                        </td>
                        <td>
                          <strong>{PURPOSE[log.purpose]}</strong>
                        </td>
                        <td className="hint">{log.modelName}</td>
                        <td>{log.masked ? <span className="chip chip-blue">{log.maskedCount}개</span> : '없음'}</td>
                        <td>
                          <span className={log.success ? 'chip chip-green' : 'chip chip-red'}>
                            {log.success ? '성공' : '실패'}
                          </span>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </>
      )}
    </div>
  );
}
