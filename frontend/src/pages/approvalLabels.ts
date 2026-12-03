export const APPROVAL_STATUS_LABEL = {
  PENDING: '대기',
  APPROVED: '승인됨',
  EDITED: '수정 승인',
  REJECTED: '거절됨',
} as const;

export const APPROVAL_TYPE_LABEL = {
  draft: '답장 초안',
  receipt: '영수증',
  task: '할 일',
  event: '일정',
  category: '분류',
  calendar: '구글 캘린더',
} as const;
