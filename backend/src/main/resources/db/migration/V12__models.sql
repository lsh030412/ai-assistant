-- 모델 모드(한 줄)와 모델·OCR 호출 로그. 로그에는 보내거나 받은 내용을 넣지 않는다.
CREATE TABLE model_settings (
    id   BOOLEAN     PRIMARY KEY DEFAULT TRUE CHECK (id),
    mode VARCHAR(10) NOT NULL CHECK (mode IN ('cloud', 'local', 'auto'))
);
INSERT INTO model_settings (mode) VALUES ('auto');

CREATE TABLE llm_logs (
    id           BIGSERIAL PRIMARY KEY,
    at           TIMESTAMPTZ NOT NULL,
    location     VARCHAR(10) NOT NULL,
    model_name   TEXT        NOT NULL,
    purpose      VARCHAR(20) NOT NULL,
    masked_count INTEGER     NOT NULL,
    success      BOOLEAN     NOT NULL
);
