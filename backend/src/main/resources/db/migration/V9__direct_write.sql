-- 마지막 변경을 사람이 직접 했거나 승인한 일정은 구글에 쓸 때 다시 승인받지 않는다(.ics로 가져온 것은 FALSE).
ALTER TABLE events ADD COLUMN direct BOOLEAN NOT NULL DEFAULT FALSE;
