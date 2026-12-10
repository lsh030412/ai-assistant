-- shared면 모든 직원이 본다. 아니면 owner_id 한 사람이, owner_id가 없으면 그 일정이 나온 대화방의 사람이 본다.
ALTER TABLE events ADD COLUMN shared BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE events ADD COLUMN owner_id BIGINT REFERENCES users (id) ON DELETE SET NULL;

-- 이미 뽑힌 것: 1:1·단체방에서 나온 일정은 그 방 사람만, 올린 파일에서 나온 일정은 올린 사람만.
UPDATE events e SET shared = FALSE WHERE EXISTS (
    SELECT 1 FROM chat_messages x JOIN chat_rooms r ON r.id = x.room_id
    WHERE x.document_id = e.source_document_id AND r.kind <> 'ALL');
UPDATE events e SET shared = FALSE, owner_id = d.owner_id FROM documents d
    WHERE d.id = e.source_document_id AND d.owner_id IS NOT NULL AND d.file_type <> 'chat_msg';
