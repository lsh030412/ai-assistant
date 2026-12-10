-- 할 일은 담당자에게만 보인다. owner_id가 비어 있으면 모두에게 보인다.
ALTER TABLE tasks ADD COLUMN owner_id BIGINT REFERENCES users (id) ON DELETE SET NULL;
-- 파일을 올린 사람. 그 파일에서 나온 할 일의 담당자가 된다.
ALTER TABLE documents ADD COLUMN owner_id BIGINT REFERENCES users (id) ON DELETE SET NULL;

-- 채팅에 올린 파일. file_path는 서버에 저장한 이름이고, body에는 원래 파일 이름이 들어간다.
ALTER TABLE chat_messages ADD COLUMN file_path TEXT;
