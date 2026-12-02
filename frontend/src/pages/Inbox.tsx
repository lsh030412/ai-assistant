import { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import {
  ApiError,
  listDocuments,
  needsCheck,
  uploadDocument,
  type DocumentFileType,
  type DocumentPage,
  type DocumentStatus,
} from '../api/client';
import './Inbox.css';

const POLL_MS = 1500;
const ACCEPT = '.eml,.txt,.png,.jpg,.jpeg,.pdf,.csv';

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
};

type ListState =
  | { kind: 'loading' }
  | { kind: 'ok'; page: DocumentPage }
  | { kind: 'error'; message: string };

type UploadFailure = { name: string; message: string };

function inFlight(status: DocumentStatus) {
  return status === 'UPLOADED' || status === 'PROCESSING';
}

/** 올리기에 실패한 이유를 사용자에게 보여 줄 문장으로 바꾼다. */
function uploadErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 413) return '파일이 너무 큽니다. 최대 10MB까지 올릴 수 있습니다.';
    if (error.status === 415)
      return '지원하지 않는 형식입니다. 메일(.eml), 카카오톡(.txt), 이미지(.png, .jpg), PDF, CSV만 올릴 수 있습니다.';
    if (error.code === 'EMPTY_FILE') return '빈 파일은 올릴 수 없습니다.';
    return `올리지 못했습니다: ${error.message}`;
  }
  return `서버에 연결하지 못했습니다: ${error instanceof Error ? error.message : String(error)}`;
}

function formatTime(iso: string): string {
  return new Date(iso).toLocaleString('ko-KR', { dateStyle: 'medium', timeStyle: 'short' });
}

export default function Inbox() {
  const [list, setList] = useState<ListState>({ kind: 'loading' });
  const [reload, setReload] = useState(0);
  const [uploading, setUploading] = useState(0);
  const [failures, setFailures] = useState<UploadFailure[]>([]);
  const [dragging, setDragging] = useState(false);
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

  const upload = useCallback(async (files: File[]) => {
    if (files.length === 0) return;
    setFailures([]);
    setUploading((n) => n + files.length);
    for (const file of files) {
      try {
        await uploadDocument(file);
      } catch (error) {
        setFailures((prev) => [...prev, { name: file.name, message: uploadErrorMessage(error) }]);
      }
      setUploading((n) => n - 1);
      setReload((n) => n + 1);
    }
  }, []);

  return (
    <>
      <h1>Inbox</h1>

      <section aria-label="파일 올리기">
        <div
          className={dragging ? 'dropzone dragging' : 'dropzone'}
          onDragOver={(event) => {
            event.preventDefault();
            setDragging(true);
          }}
          onDragLeave={() => setDragging(false)}
          onDrop={(event) => {
            event.preventDefault();
            setDragging(false);
            void upload(Array.from(event.dataTransfer.files));
          }}
        >
          <p>여기에 파일을 끌어다 놓거나 선택하세요.</p>
          <p className="hint">메일(.eml), 카카오톡(.txt), 이미지(.png, .jpg), PDF, CSV · 파일당 최대 10MB</p>
          <input
            type="file"
            multiple
            accept={ACCEPT}
            aria-label="파일 선택"
            onChange={(event) => {
              void upload(Array.from(event.target.files ?? []));
              event.target.value = '';
            }}
          />
        </div>
        {uploading > 0 && <p role="status">올리는 중… ({uploading}개 남음)</p>}
        {failures.length > 0 && (
          <ul role="alert" className="failures">
            {failures.map((failure, index) => (
              <li key={`${failure.name}-${index}`}>
                <strong>{failure.name}</strong>: {failure.message}
              </li>
            ))}
          </ul>
        )}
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
          <p>아직 올린 문서가 없습니다. 위에서 파일을 올려 보세요.</p>
        )}
        {list.kind === 'ok' && list.page.items.length > 0 && (
          <>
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
                      <Link to={`/documents/${item.id}`}>{item.title ?? item.originalFilename ?? `문서 ${item.id}`}</Link>
                    </td>
                    <td>{item.fileType ? FILE_TYPE_LABEL[item.fileType] : '-'}</td>
                    <td>
                      {item.category ?? '-'}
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
