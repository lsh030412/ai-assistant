-- 단계 2: 이해 파이프라인. 분류·요약·추출 결과와 호출 결과 캐시.
ALTER TABLE documents ADD COLUMN processed_by VARCHAR(10) CHECK (processed_by IN ('cloud', 'local'));
ALTER TABLE documents ADD COLUMN warnings TEXT;

CREATE TABLE tasks (
    id                 BIGSERIAL PRIMARY KEY,
    title              TEXT        NOT NULL,
    due                DATE,
    done               BOOLEAN     NOT NULL DEFAULT FALSE,
    note               TEXT,
    origin             VARCHAR(10) NOT NULL CHECK (origin IN ('manual', 'ai')),
    evidence           TEXT,
    source_document_id BIGINT REFERENCES documents (id) ON DELETE CASCADE,
    created_at         TIMESTAMPTZ NOT NULL
);
CREATE INDEX tasks_document_idx ON tasks (source_document_id);

CREATE TABLE events (
    id                 BIGSERIAL PRIMARY KEY,
    title              TEXT        NOT NULL,
    start_at           TIMESTAMPTZ NOT NULL,
    end_at             TIMESTAMPTZ,
    all_day            BOOLEAN     NOT NULL DEFAULT FALSE,
    location           TEXT,
    note               TEXT,
    origin             VARCHAR(10) NOT NULL CHECK (origin IN ('manual', 'ai', 'google')),
    evidence           TEXT,
    source_document_id BIGINT REFERENCES documents (id) ON DELETE CASCADE,
    created_at         TIMESTAMPTZ NOT NULL
);
CREATE INDEX events_document_idx ON events (source_document_id);

-- 거래처·금액. 같은 거래처는 표기가 달라도 한 행이다(entity_aliases에 다른 표기를 쌓는다).
CREATE TABLE entities (
    id         BIGSERIAL PRIMARY KEY,
    type       VARCHAR(10) NOT NULL CHECK (type IN ('company', 'person', 'amount', 'date', 'item')),
    name       TEXT        NOT NULL,
    key        TEXT        NOT NULL,
    value      BIGINT,
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (type, key)
);

CREATE TABLE entity_aliases (
    id        BIGSERIAL PRIMARY KEY,
    entity_id BIGINT NOT NULL REFERENCES entities (id) ON DELETE CASCADE,
    alias     TEXT   NOT NULL,
    key       TEXT   NOT NULL UNIQUE
);

CREATE TABLE document_entities (
    document_id BIGINT NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    entity_id   BIGINT NOT NULL REFERENCES entities (id) ON DELETE CASCADE,
    evidence    TEXT   NOT NULL,
    PRIMARY KEY (document_id, entity_id)
);

-- 같은 입력(문서 내용·프롬프트·모델)에는 모델을 다시 부르지 않는다. 검증을 통과한 응답만 저장한다.
CREATE TABLE llm_cache (
    cache_key  CHAR(64) PRIMARY KEY,
    model      TEXT        NOT NULL,
    response   TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);
