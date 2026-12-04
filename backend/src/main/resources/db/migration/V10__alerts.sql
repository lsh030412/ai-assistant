-- 알림은 규칙이 점검할 때 만든다. 미룬 시각을 남기려고 저장한다. alert_key는 종류와 대상으로 하나.
CREATE TABLE alerts (
    id            BIGSERIAL PRIMARY KEY,
    alert_key     VARCHAR(100) NOT NULL UNIQUE,
    kind          VARCHAR(20)  NOT NULL CHECK (kind IN ('DEADLINE', 'UNANSWERED', 'EVENT_CONFLICT')),
    title         TEXT         NOT NULL,
    detail        TEXT         NOT NULL,
    priority      INTEGER      NOT NULL,
    target_type   VARCHAR(10)  NOT NULL,
    target_id     BIGINT       NOT NULL,
    document_id   BIGINT,
    done          BOOLEAN      NOT NULL DEFAULT FALSE,
    snoozed_until TIMESTAMPTZ,
    created_at    TIMESTAMPTZ  NOT NULL
);

-- 하루에 한 글. 대상이 바뀌면 새로 만든다.
CREATE TABLE briefings (
    briefing_date DATE        PRIMARY KEY,
    input_hash    VARCHAR(64) NOT NULL,
    body          TEXT        NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL
);
