-- 비서에게 시킨 일의 결과에는 대화 내용이 담길 수 있어 시킨 사람만 본다.
ALTER TABLE agent_plans ADD COLUMN owner_id BIGINT REFERENCES users (id) ON DELETE CASCADE;
