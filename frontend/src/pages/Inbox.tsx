import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { FileTextIcon, ImageIcon, MailIcon, MessageSquareIcon, TableIcon } from 'lucide-react';
import {
  listDocuments,
  needsCheck,
  type DocumentFileType,
  type DocumentPage,
  type DocumentStatus,
} from '../api/client';
import UploadBox from './UploadBox';
import './Inbox.css';

const POLL_MS = 1500;

const STATUS_LABEL: Record<DocumentStatus, string> = {
  UPLOADED: '접수됨',
  PROCESSING: '처리 중',
  READY: '완료',
  FAILED: '실패',
};

const FILE_TYPE_LABEL: Record<DocumentFileType, string> = {
  eml: '메일',
  kakao_txt: '카카오톡',
  image: '이미지',
  pdf: 'PDF',
  csv: 'CSV',
  slack_msg: 'Slack',
  chat_msg: '메신저',
};

type ListState =
  | { kind: 'loading' }
  | { kind: 'ok'; page: DocumentPage }
  | { kind: 'error'; message: string };

function inFlight(status: DocumentStatus) {
  return status === 'UPLOADED' || status === 'PROCESSING';
}

const FILE_ICON = {
  eml: MailIcon,
  kakao_txt: MessageSquareIcon,
  image: ImageIcon,
  pdf: FileTextIcon,
  csv: TableIcon,
  slack_msg: MessageSquareIcon,
  chat_msg: MessageSquareIcon,
} as const;

function FileIcon({ type }: { type?: DocumentFileType }) {
  const Icon = (type && FILE_ICON[type]) || FileTextIcon;
  return (
    <span className={`file-icon file-${type ?? 'pdf'}`}>
      <Icon size={18} aria-hidden="true" />
    </span>
  );
}

function formatTime(iso: string): string {
  return new Date(iso).toLocaleString('ko-KR', { dateStyle: 'medium', timeStyle: 'short' });
}

export default function Inbox() {
  const [list, setList] = useState<ListState>({ kind: 'loading' });
  const [reload, setReload] = useState(0);
  const hasData = useRef(false);

  // 목록을 불러오고, 처리 중인 문서가 있으면 계속 다시 불러온다.
  useEffect(() => {
    let ignore = false;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const load = async () => {
      let retry: boolean;
      try {
        const page = await listDocuments();
        if (ignore) return;
        hasData.current = true;
        setList({ kind: 'ok', page });
        retry = page.items.some((item) => inFlight(item.status));
      } catch (error) {
        if (ignore) return;
        // 이미 보여 주던 목록은 그대로 두고 다시 시도한다. 처음부터 못 불렀으면 오류를 보여 준다.
        retry = hasData.current;
        if (!hasData.current) {
          setList({ kind: 'error', message: error instanceof Error ? error.message : String(error) });
        }
      }
      if (retry) timer = setTimeout(load, POLL_MS);
    };
    void load();
    return () => {
      ignore = true;
      clearTimeout(timer);
    };
  }, [reload]);

  return (
    <>
      <h1>받은 자료</h1>

      <section aria-label="파일 올리기" className="plain">
        <UploadBox onUploaded={() => setReload((n) => n + 1)} />
      </section>

      <section aria-label="문서 목록">
        <h2>문서</h2>
        {list.kind === 'loading' && <p role="status">문서를 불러오는 중…</p>}
        {list.kind === 'error' && (
          <div role="alert">
            <p>문서 목록을 불러오지 못했습니다: {list.message}</p>
            <button
              type="button"
              onClick={() => {
                setList({ kind: 'loading' });
                setReload((n) => n + 1);
              }}
            >
              다시 불러오기
            </button>
          </div>
        )}
        {list.kind === 'ok' && list.page.items.length === 0 && (
          <p className="empty">아직 올린 문서가 없습니다. 위에서 파일을 올려 보세요.</p>
        )}
        {list.kind === 'ok' && list.page.items.length > 0 && (
          <>
            <div className="table-scroll">
            <table className="documents">
              <thead>
                <tr>
                  <th scope="col">제목</th>
                  <th scope="col">종류</th>
                  <th scope="col">분류</th>
                  <th scope="col">상태</th>
                  <th scope="col">올린 시각</th>
                </tr>
              </thead>
              <tbody>
                {list.page.items.map((item) => (
                  <tr key={item.id}>
                    <td>
                      <div className="doc-title">
                        <FileIcon type={item.fileType} />
                        <Link to={`/documents/${item.id}`}>{item.title ?? item.originalFilename ?? `문서 ${item.id}`}</Link>
                      </div>
                    </td>
                    <td>{item.fileType ? FILE_TYPE_LABEL[item.fileType] : '-'}</td>
                    <td>
                      {item.category ? <span className="chip">{item.category}</span> : '-'}
                      {needsCheck(item.confidence) && <span className="badge badge-check">확인 필요</span>}
                    </td>
                    <td>
                      <span className={`badge badge-${item.status.toLowerCase()}`}>{STATUS_LABEL[item.status]}</span>
                    </td>
                    <td>
                      <time dateTime={item.createdAt}>{formatTime(item.createdAt)}</time>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            </div>
            {list.page.total > list.page.items.length && (
              <p className="hint">
                전체 {list.page.total}건 중 최근 {list.page.items.length}건을 보여 줍니다.
              </p>
            )}
          </>
        )}
      </section>
    </>
  );
}
