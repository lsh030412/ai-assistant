-- 단계 4: 승인함, 자율 단계, 실행 이력.
-- ref_id: task·event·receipt는 해당 행의 id, draft·category는 문서 id.
CREATE TABLE approval_items (
    id                 BIGSERIAL PRIMARY KEY,
    type               VARCHAR(10) NOT NULL CHECK (type IN ('draft', 'receipt', 'task', 'event', 'category')),
    ref_id             BIGINT      NOT NULL,
    document_id        BIGINT      NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    status             VARCHAR(10) NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'EDITED', 'REJECTED')),
    autonomy           VARCHAR(10) NOT NULL CHECK (autonomy IN ('AUTO', 'NOTIFY', 'APPROVAL')),
    body_final         TEXT,
    suggested_category VARCHAR(20),
    created_at         TIMESTAMPTZ NOT NULL,
    UNIQUE (type, ref_id)
);
CREATE INDEX approval_items_document_idx ON approval_items (document_id);
CREATE INDEX approval_items_status_idx ON approval_items (status, id DESC);

CREATE TABLE autonomy_policy (
    action_type VARCHAR(30) PRIMARY KEY,
    level       VARCHAR(10) NOT NULL CHECK (level IN ('AUTO', 'NOTIFY', 'APPROVAL'))
);

CREATE TABLE action_log (
    id           BIGSERIAL PRIMARY KEY,
    kind         VARCHAR(40) NOT NULL,
    summary      TEXT        NOT NULL,
    approval_id  BIGINT      NOT NULL REFERENCES approval_items (id) ON DELETE CASCADE,
    document_id  BIGINT      NOT NULL,
    autonomy     VARCHAR(10) NOT NULL,
    undo_payload TEXT        NOT NULL,
    executed_at  TIMESTAMPTZ NOT NULL,
    undone_at    TIMESTAMPTZ
);

-- 이미 처리된 문서의 AI 결과는 승인 대기로 채운다.
INSERT INTO approval_items (type, ref_id, document_id, status, autonomy, created_at)
SELECT 'task', t.id, t.source_document_id, 'PENDING', 'APPROVAL', now() FROM tasks t
JOIN documents d ON d.id = t.source_document_id WHERE t.origin = 'ai' AND d.status = 'READY';

INSERT INTO approval_items (type, ref_id, document_id, status, autonomy, created_at)
SELECT 'event', e.id, e.source_document_id, 'PENDING', 'APPROVAL', now() FROM events e
JOIN documents d ON d.id = e.source_document_id WHERE e.origin = 'ai' AND d.status = 'READY';

INSERT INTO approval_items (type, ref_id, document_id, status, autonomy, created_at)
SELECT 'draft', d.id, d.id, 'PENDING', 'APPROVAL', now() FROM documents d
WHERE d.status = 'READY' AND d.draft_body IS NOT NULL;

INSERT INTO approval_items (type, ref_id, document_id, status, autonomy, created_at)
SELECT 'receipt', r.id, r.source_document_id, 'PENDING', 'APPROVAL', now() FROM receipts r
JOIN documents d ON d.id = r.source_document_id WHERE r.status = 'PENDING' AND d.status = 'READY';

INSERT INTO approval_items (type, ref_id, document_id, status, autonomy, suggested_category, created_at)
SELECT 'category', d.id, d.id, 'PENDING', 'APPROVAL', d.category, now() FROM documents d
WHERE d.status = 'READY' AND d.category IS NOT NULL AND d.confidence < 0.7;
