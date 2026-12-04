-- 단계 6B: 일정관리와 구글 캘린더.
-- dirty: 구글에 아직 반영하지 않은 변경이 있다(거절하면 FALSE가 되어 다시 고치기 전에는 올리지 않는다).
-- 지운 일정·할 일은 승인 이력과 구글 삭제를 위해 행을 남긴다.
ALTER TABLE events
    ADD COLUMN google_event_id TEXT UNIQUE,
    ADD COLUMN dirty           BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN ics_uid         TEXT UNIQUE,
    ADD COLUMN deleted_at      TIMESTAMPTZ;

ALTER TABLE tasks ADD COLUMN deleted_at TIMESTAMPTZ;

CREATE TABLE calendar_account (
    id            INT PRIMARY KEY CHECK (id = 1),
    refresh_token TEXT,
    sync_token    TEXT,
    last_sync_at  TIMESTAMPTZ,
    error         TEXT
);

-- 구글에 쓰기 한 건. 승인 항목(type='calendar')의 ref_id다.
CREATE TABLE calendar_writes (
    id              BIGSERIAL PRIMARY KEY,
    event_id        BIGINT      NOT NULL REFERENCES events (id) ON DELETE CASCADE,
    op              VARCHAR(6)  NOT NULL CHECK (op IN ('CREATE', 'UPDATE', 'DELETE')),
    google_event_id TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL
);
CREATE INDEX calendar_writes_event_idx ON calendar_writes (event_id);

ALTER TABLE approval_items DROP CONSTRAINT approval_items_type_check;
ALTER TABLE approval_items ADD CONSTRAINT approval_items_type_check
    CHECK (type IN ('draft', 'receipt', 'task', 'event', 'category', 'calendar'));
-- 구글 쓰기 항목은 문서에 속하지 않는다.
ALTER TABLE approval_items ALTER COLUMN document_id DROP NOT NULL;
ALTER TABLE action_log ALTER COLUMN document_id DROP NOT NULL;
