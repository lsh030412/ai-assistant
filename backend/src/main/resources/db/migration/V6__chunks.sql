-- 단계 5: 업무 기억. 문서 원문을 나눈 조각과 임베딩(bge-m3, 1024차원). 문서가 적어 벡터 인덱스 없이 전수 비교한다.
CREATE TABLE chunks (
    id          BIGSERIAL PRIMARY KEY,
    document_id BIGINT       NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    seq         INTEGER      NOT NULL,
    content     TEXT         NOT NULL,
    model       VARCHAR(100) NOT NULL,
    embedding   vector(1024) NOT NULL,
    UNIQUE (document_id, seq)
);
