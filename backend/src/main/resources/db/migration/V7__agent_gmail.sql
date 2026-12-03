-- 단계 6: 플래너 계획과 Gmail 연동.
CREATE TABLE agent_plans (
    id         BIGSERIAL PRIMARY KEY,
    command    TEXT        NOT NULL,
    status     VARCHAR(10) NOT NULL CHECK (status IN ('PLANNED', 'RUNNING', 'DONE', 'FAILED')),
    message    TEXT,
    steps      TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

-- 연결한 Gmail 계정은 하나다. refresh_token은 이 로컬 DB에만 두고 응답·로그에 넣지 않는다.
CREATE TABLE gmail_account (
    id            SMALLINT PRIMARY KEY CHECK (id = 1),
    refresh_token TEXT,
    account       TEXT,
    last_sync_at  TIMESTAMPTZ,
    error         TEXT
);

-- Gmail 메시지 id. 같은 메일을 두 번 저장하지 않는다.
ALTER TABLE documents ADD COLUMN external_id TEXT UNIQUE;
