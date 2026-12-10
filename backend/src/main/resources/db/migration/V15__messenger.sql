-- 사내 메신저와 로그인.
ALTER TABLE documents DROP CONSTRAINT documents_source_check;
ALTER TABLE documents ADD CONSTRAINT documents_source_check
    CHECK (source IN ('upload', 'gmail', 'kakao_txt', 'slack', 'messenger'));
ALTER TABLE documents DROP CONSTRAINT documents_file_type_check;
ALTER TABLE documents ADD CONSTRAINT documents_file_type_check
    CHECK (file_type IN ('eml', 'kakao_txt', 'image', 'pdf', 'csv', 'slack_msg', 'chat_msg'));

CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    login_id      VARCHAR(30) NOT NULL UNIQUE,
    name          VARCHAR(30) NOT NULL,
    password_hash TEXT        NOT NULL,
    admin         BOOLEAN     NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE chat_rooms (
    id         BIGSERIAL PRIMARY KEY,
    kind       VARCHAR(10) NOT NULL CHECK (kind IN ('ALL', 'GROUP', 'DIRECT')),
    name       VARCHAR(50),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO chat_rooms (kind, name) VALUES ('ALL', '전체');

CREATE TABLE chat_members (
    room_id      BIGINT NOT NULL REFERENCES chat_rooms (id) ON DELETE CASCADE,
    user_id      BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    last_read_id BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (room_id, user_id)
);

-- document_id가 비어 있으면 아직 AI가 정리하지 않은 메시지다.
CREATE TABLE chat_messages (
    id          BIGSERIAL PRIMARY KEY,
    room_id     BIGINT        NOT NULL REFERENCES chat_rooms (id) ON DELETE CASCADE,
    user_id     BIGINT        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    body        VARCHAR(2000) NOT NULL,
    sent_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    document_id BIGINT
);
CREATE INDEX chat_messages_room ON chat_messages (room_id, id);
