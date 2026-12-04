-- 말투 규칙. 모델이 뽑은 것은 꺼진 상태로 만들고 사람이 켠다. example은 규칙의 근거가 된 수정 후 글.
CREATE TABLE style_rules (
    id                 BIGSERIAL PRIMARY KEY,
    text               VARCHAR(200) NOT NULL,
    scope              TEXT,
    active             BOOLEAN      NOT NULL DEFAULT FALSE,
    evidence           TEXT,
    example            TEXT,
    source_document_id BIGINT REFERENCES documents (id) ON DELETE SET NULL,
    created_at         TIMESTAMPTZ  NOT NULL
);

-- 초안을 만들 때 적용한 규칙의 그때 모습(JSON 배열)
ALTER TABLE documents ADD COLUMN draft_rules TEXT;
