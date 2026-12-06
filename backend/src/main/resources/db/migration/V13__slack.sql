-- 단계 11: Slack 입력과 알림.
ALTER TABLE documents DROP CONSTRAINT documents_source_check;
ALTER TABLE documents ADD CONSTRAINT documents_source_check
    CHECK (source IN ('upload', 'gmail', 'kakao_txt', 'slack'));
ALTER TABLE documents DROP CONSTRAINT documents_file_type_check;
ALTER TABLE documents ADD CONSTRAINT documents_file_type_check
    CHECK (file_type IN ('eml', 'kakao_txt', 'image', 'pdf', 'csv', 'slack_msg'));

-- 알림 하나는 Slack으로 한 번만 보낸다.
ALTER TABLE alerts ADD COLUMN slack_notified_at TIMESTAMPTZ;

-- 설정은 한 줄. 알림 보내기는 꺼진 채로 시작한다.
CREATE TABLE slack_settings (
    id             SMALLINT PRIMARY KEY CHECK (id = 1),
    notify_enabled BOOLEAN NOT NULL DEFAULT FALSE
);
INSERT INTO slack_settings (id, notify_enabled) VALUES (1, FALSE);

-- 마지막으로 Slack에서 메시지를 받은 시각과 마지막 오류.
CREATE TABLE slack_state (
    id           SMALLINT PRIMARY KEY CHECK (id = 1),
    last_sync_at TIMESTAMPTZ,
    error        TEXT
);
INSERT INTO slack_state (id) VALUES (1);

-- Slack으로 나간 글 전체. 나간 것을 사용자가 그대로 볼 수 있게 남긴다.
CREATE TABLE slack_sent (
    id       BIGSERIAL PRIMARY KEY,
    kind     VARCHAR(10) NOT NULL CHECK (kind IN ('ALERT', 'BRIEFING', 'TEST')),
    text     TEXT        NOT NULL,
    alert_id BIGINT,
    sent_at  TIMESTAMPTZ NOT NULL,
    success  BOOLEAN     NOT NULL,
    error    TEXT
);
