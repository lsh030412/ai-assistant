-- 사람이 누른 답장 메일 보내기. 보내기 권한은 다시 연결해 허용해야 생긴다.
ALTER TABLE gmail_account ADD COLUMN can_send BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE approval_items ADD COLUMN sent_to TEXT;
ALTER TABLE approval_items ADD COLUMN sent_at TIMESTAMPTZ;
