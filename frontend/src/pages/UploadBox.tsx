import { useState } from 'react';
import { UploadIcon } from 'lucide-react';
import { ApiError, uploadDocument } from '../api/client';
import './Inbox.css';

const ACCEPT = '.eml,.txt,.png,.jpg,.jpeg,.pdf,.csv';

type UploadFailure = { name: string; message: string };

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

/** 파일을 끌어다 놓거나 골라 올린다. 한 개를 올릴 때마다 onUploaded를 부른다. */
export default function UploadBox({ onUploaded }: { onUploaded: () => void }) {
  const [uploading, setUploading] = useState(0);
  const [failures, setFailures] = useState<UploadFailure[]>([]);
  const [dragging, setDragging] = useState(false);

  const upload = async (files: File[]) => {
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
      onUploaded();
    }
  };

  return (
    <>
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
        <span className="drop-icon">
          <UploadIcon size={22} aria-hidden="true" />
        </span>
        <p className="drop-title">파일을 끌어다 놓으세요</p>
        <p className="hint">메일(.eml), 카카오톡(.txt), 이미지(.png, .jpg), PDF, CSV · 파일당 최대 10MB</p>
        <label className="drop-button">
          파일 선택
          <input
            type="file"
            className="visually-hidden"
            multiple
            accept={ACCEPT}
            aria-label="파일 선택"
            onChange={(event) => {
              void upload(Array.from(event.target.files ?? []));
              event.target.value = '';
            }}
          />
        </label>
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
    </>
  );
}
