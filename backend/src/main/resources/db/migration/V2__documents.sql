-- 단계 1: 입력·저장. 올린 파일 한 건이 문서 한 건이다.
CREATE TABLE documents (
    id                BIGSERIAL PRIMARY KEY,
    source            VARCHAR(20)  NOT NULL CHECK (source IN ('upload', 'gmail', 'kakao_txt')),
    file_type         VARCHAR(20)  NOT NULL CHECK (file_type IN ('eml', 'kakao_txt', 'image', 'pdf', 'csv')),
    original_filename TEXT,
    stored_path       TEXT,
    title             TEXT         NOT NULL,
    sender            TEXT,
    received_at       TIMESTAMPTZ,
    raw_text          TEXT,
    summary           TEXT,
    category          VARCHAR(20),
    confidence        REAL,
    status            VARCHAR(20)  NOT NULL CHECK (status IN ('UPLOADED', 'PROCESSING', 'READY', 'FAILED')),
    failure_reason    TEXT,
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL
);

CREATE INDEX documents_created_idx ON documents (created_at DESC, id DESC);
CREATE INDEX documents_status_idx ON documents (status);
