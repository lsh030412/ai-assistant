ALTER TABLE documents ADD COLUMN needs_reply BOOLEAN;
ALTER TABLE documents ADD COLUMN draft_body TEXT;
ALTER TABLE documents ADD COLUMN draft_created_at TIMESTAMPTZ;

CREATE TABLE receipts (
    id                 BIGSERIAL PRIMARY KEY,
    source_document_id BIGINT      NOT NULL UNIQUE REFERENCES documents (id) ON DELETE CASCADE,
    status             VARCHAR(20) NOT NULL,
    vendor             TEXT,
    receipt_date       DATE,
    total              BIGINT,
    items              TEXT        NOT NULL,
    edited             BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at         TIMESTAMPTZ NOT NULL
);

CREATE TABLE ocr_cache (
    content_hash CHAR(64)    PRIMARY KEY,
    text         TEXT        NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL
);
