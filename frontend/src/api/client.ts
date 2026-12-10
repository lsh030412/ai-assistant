import type { components, paths } from './schema';

export type Health =
  paths['/api/health']['get']['responses'][200]['content']['application/json'];
type ErrorBody = Partial<components['schemas']['Error']>;

export class ApiError extends Error {
  readonly status: number;
  readonly code?: string;

  constructor(status: number, body: ErrorBody | null) {
    super(body?.message ?? `HTTP ${status}`);
    this.name = 'ApiError';
    this.status = status;
    this.code = body?.code;
  }
}

// 백엔드 주소는 환경 변수로만 받는다. 기본값을 두지 않는다.
function apiBase(): string {
  const base: string | undefined = import.meta.env.VITE_API_BASE;
  if (!base) throw new Error('VITE_API_BASE 환경 변수가 설정되지 않았습니다.');
  return base.replace(/\/+$/, '');
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`${apiBase()}${path}`, {
    ...init,
    // 로그인 쿠키를 함께 보낸다.
    credentials: 'include',
    headers: { Accept: 'application/json', ...init?.headers },
  });
  // 로그인이 풀렸으면 로그인 화면으로 돌아간다.
  if (response.status === 401 && !path.startsWith('/api/auth/')) window.dispatchEvent(new Event('auth-expired'));
  if (!response.ok) {
    const body = (await response.json().catch(() => null)) as ErrorBody | null;
    throw new ApiError(response.status, body);
  }
  // 삭제는 본문 없이 204로 끝난다.
  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

export const getHealth = () => request<Health>('/api/health');

export type DocumentSummary = components['schemas']['DocumentSummary'];
export type DocumentStatus = components['schemas']['DocumentStatus'];
export type DocumentFileType = components['schemas']['DocumentFileType'];
export type DocumentPage =
  paths['/api/documents']['get']['responses'][200]['content']['application/json'];
export type UploadResult =
  paths['/api/uploads']['post']['responses'][202]['content']['application/json'];

/** 최신순 문서 목록 */
export const listDocuments = (size = 50) => request<DocumentPage>(`/api/documents?size=${size}`);

/** 파일 하나를 올린다. 접수되면 UPLOADED 상태의 문서 번호를 돌려준다. */
export function uploadDocument(file: File): Promise<UploadResult> {
  const form = new FormData();
  form.append('file', file);
  // Content-Type은 브라우저가 경계 문자열과 함께 정한다.
  return request<UploadResult>('/api/uploads', { method: 'POST', body: form });
}

export type DocumentDetail = components['schemas']['DocumentDetail'];

export const getDocument = (id: number | string) => request<DocumentDetail>(`/api/documents/${id}`);

/** 실패한 문서를 다시 처리한다. 접수되면 UPLOADED 상태가 된다. */
export const reprocessDocument = (id: number | string) =>
  request<UploadResult>(`/api/documents/${id}/reprocess`, { method: 'POST' });

/** 확신도가 이 값보다 낮으면 화면에 "확인 필요"를 보인다. */
export const CONFIDENCE_THRESHOLD = 0.7;

export const needsCheck = (confidence: number | null | undefined) =>
  confidence != null && confidence < CONFIDENCE_THRESHOLD;

export type Receipt = components['schemas']['Receipt'];
export type ReceiptUpdate = components['schemas']['ReceiptUpdate'];

export const listReceipts = () => request<{ items: Receipt[]; total: number }>('/api/receipts');
export const getReceipt = (id: number) => request<Receipt>(`/api/receipts/${id}`);

/** 영수증 필드를 통째로 바꾼다. */
export const updateReceipt = (id: number, update: ReceiptUpdate) =>
  request<Receipt>(`/api/receipts/${id}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(update),
  });

/** 올린 원본 파일의 주소 */
export const originalUrl = (documentId: number) => `${apiBase()}/api/documents/${documentId}/original`;

export type Category = components['schemas']['Category'];
export const CATEGORIES: Category[] = ['견적/주문', '결제/정산', '일정/약속', '문의/요청', '서류/증빙', '공지/광고', '기타'];

export type ApprovalItem = components['schemas']['ApprovalItem'];
export type ActionLog = components['schemas']['ActionLog'];
export type AutonomyLevel = components['schemas']['AutonomyLevel'];
export type AutonomySettings = components['schemas']['AutonomySettings'];
export type ApprovalEdit = NonNullable<
  paths['/api/approvals/{id}/edit']['post']['requestBody']
>['content']['application/json'];

const sendJson = (method: string, body: unknown): RequestInit => ({
  method,
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify(body),
});

export const listApprovals = () => request<{ items: ApprovalItem[]; total: number }>('/api/approvals');
export const approveItem = (id: number) => request<ApprovalItem>(`/api/approvals/${id}/approve`, { method: 'POST' });
export const rejectItem = (id: number) => request<ApprovalItem>(`/api/approvals/${id}/reject`, { method: 'POST' });
export const editApproval = (id: number, edit: ApprovalEdit) =>
  request<ApprovalItem>(`/api/approvals/${id}/edit`, sendJson('POST', edit));
export const sendReply = (id: number, to: string, bodyFinal: string) =>
  request<ApprovalItem>(`/api/approvals/${id}/send`, sendJson('POST', { to, bodyFinal }));
export const listActions = () => request<{ items: ActionLog[]; total: number }>('/api/actions');
export const undoAction = (id: number) => request<ActionLog>(`/api/actions/${id}/undo`, { method: 'POST' });
export const getAutonomy = () => request<AutonomySettings>('/api/settings/autonomy');
export const updateAutonomy = (changes: AutonomySettings) =>
  request<AutonomySettings>('/api/settings/autonomy', sendJson('PUT', changes));

export type AskResponse = components['schemas']['AskResponse'];

/** 업무 기억에 묻는다. 근거가 없으면 found=false */
export const askMemory = (question: string) => request<AskResponse>('/api/memory/ask', sendJson('POST', { question }));

export type Plan = components['schemas']['Plan'];
export type PlanStep = components['schemas']['PlanStep'];
export type IntegrationStatus = components['schemas']['IntegrationStatus'];
export type GmailSyncResult =
  paths['/api/gmail/sync']['post']['responses'][202]['content']['application/json'];

/** 명령으로 계획만 만든다. 실행은 executePlan으로 승인해야 한다. */
export const createPlan = (command: string) => request<Plan>('/api/agent/plans', sendJson('POST', { command }));
export const getPlan = (id: number) => request<Plan>(`/api/agent/plans/${id}`);
export const executePlan = (id: number) => request<Plan>(`/api/agent/plans/${id}/execute`, { method: 'POST' });

export const getGmailStatus = () => request<IntegrationStatus>('/api/gmail/status');
export const getGmailConnect = () => request<{ authUrl: string }>('/api/gmail/connect');
export const syncGmail = () => request<GmailSyncResult>('/api/gmail/sync', { method: 'POST' });

export type SlackSettings = components['schemas']['SlackSettings'];
export type SlackSent = components['schemas']['SlackSent'];
export type SlackSyncResult = paths['/api/slack/sync']['post']['responses'][202]['content']['application/json'];

export const getSlackStatus = () => request<IntegrationStatus>('/api/slack/status');
export const syncSlack = () => request<SlackSyncResult>('/api/slack/sync', { method: 'POST' });
export const sendSlackTest = () => request<SlackSent>('/api/slack/test', { method: 'POST' });
export const sendSlackBriefing = () => request<SlackSent>('/api/slack/briefing', { method: 'POST' });
export const listSlackSent = () => request<{ items: SlackSent[]; total: number }>('/api/slack/sent');
export const getSlackSettings = () => request<SlackSettings>('/api/settings/slack');
export const updateSlackSettings = (notifyEnabled: boolean) =>
  request<SlackSettings>('/api/settings/slack', sendJson('PUT', { notifyEnabled }));

export type CalendarEvent = components['schemas']['Event'];
export type EventInput = components['schemas']['EventInput'];
export type CalendarTask = components['schemas']['Task'];
export type TaskInput = components['schemas']['TaskInput'];
export type CalendarSyncResult =
  paths['/api/calendar/google/sync']['post']['responses'][200]['content']['application/json'];
export type IcsImportResult =
  paths['/api/calendar/import.ics']['post']['responses'][200]['content']['application/json'];

export const listEvents = () => request<{ items: CalendarEvent[]; total: number }>('/api/events');
export const createEvent = (input: EventInput) => request<CalendarEvent>('/api/events', sendJson('POST', input));
export const updateEvent = (id: number, input: EventInput) =>
  request<CalendarEvent>(`/api/events/${id}`, sendJson('PUT', input));
export const deleteEvent = (id: number) => request<void>(`/api/events/${id}`, { method: 'DELETE' });

export const listTasks = () => request<{ items: CalendarTask[]; total: number }>('/api/tasks');
export const createTask = (input: TaskInput) => request<CalendarTask>('/api/tasks', sendJson('POST', input));
export const updateTask = (id: number, input: TaskInput) =>
  request<CalendarTask>(`/api/tasks/${id}`, sendJson('PUT', input));
export const deleteTask = (id: number) => request<void>(`/api/tasks/${id}`, { method: 'DELETE' });

export const getCalendarStatus = () => request<IntegrationStatus>('/api/calendar/google/status');
export const getCalendarConnect = () =>
  request<{ authUrl: string }>('/api/calendar/google/connect', { method: 'POST' });
export const syncCalendar = () => request<CalendarSyncResult>('/api/calendar/google/sync', { method: 'POST' });

export const icsExportUrl = () => `${apiBase()}/api/calendar/export.ics`;

export function importIcs(file: File): Promise<IcsImportResult> {
  const form = new FormData();
  form.append('file', file);
  return request<IcsImportResult>('/api/calendar/import.ics', { method: 'POST', body: form });
}

export type Alert = components['schemas']['Alert'];
export type Briefing = components['schemas']['Briefing'];

export const listAlerts = (status: 'ACTIVE' | 'SNOOZED') =>
  request<{ items: Alert[]; total: number }>(`/api/alerts?status=${status}`);
export const snoozeAlert = (id: number, until: string) =>
  request<Alert>(`/api/alerts/${id}/snooze`, sendJson('POST', { until }));
export const scanAlerts = () => request<{ created: number }>('/api/alerts/scan', { method: 'POST' });
export const getBriefing = () => request<Briefing>('/api/briefing/today');

export type StyleRule = components['schemas']['StyleRule'];

export const listStyleRules = () => request<{ items: StyleRule[]; total: number }>('/api/style-rules');
export const updateStyleRule = (id: number, change: { text?: string; active?: boolean }) =>
  request<StyleRule>(`/api/style-rules/${id}`, sendJson('PUT', change));
export const deleteStyleRule = (id: number) => request<void>(`/api/style-rules/${id}`, { method: 'DELETE' });

export type ModelSettings = components['schemas']['ModelSettings'];
export type LlmCallLog = components['schemas']['LlmCallLog'];

export const getModelSettings = () => request<ModelSettings>('/api/settings/model');
export const updateModelSettings = (mode: ModelSettings['mode']) =>
  request<ModelSettings>('/api/settings/model', sendJson('PUT', { mode }));
export const listLlmLogs = () => request<{ items: LlmCallLog[]; total: number }>('/api/llm-logs');

export type User = components['schemas']['User'];
export type AuthStatus = components['schemas']['AuthStatus'];
export type ChatRoom = components['schemas']['ChatRoom'];
export type ChatMessage = components['schemas']['ChatMessage'];
type NewUser = { loginId: string; name: string; password: string };

const post = <T>(path: string, body?: unknown) =>
  request<T>(path, body === undefined ? { method: 'POST' } : { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });

export const getAuthStatus = () => request<AuthStatus>('/api/auth/status');
export const setupAccount = (user: NewUser) => post<User>('/api/auth/setup', user);
export const login = (loginId: string, password: string) => post<User>('/api/auth/login', { loginId, password });
export const logout = () => post<void>('/api/auth/logout');
export const addUser = (user: NewUser) => post<User>('/api/auth/users', user);
export const listUsers = () => request<{ items: User[] }>('/api/chat/users');
export const listRooms = () => request<{ items: ChatRoom[] }>('/api/chat/rooms');
export const createRoom = (memberIds: number[], name: string) => post<ChatRoom>('/api/chat/rooms', { memberIds, name });
export const listMessages = (roomId: number, after: number) =>
  request<{ items: ChatMessage[] }>(`/api/chat/rooms/${roomId}/messages?after=${after}`);
export const sendChatFile = (roomId: number, file: File) => {
  const form = new FormData();
  form.append('file', file);
  return request<ChatMessage>(`/api/chat/rooms/${roomId}/files`, { method: 'POST', body: form });
};
/** 사진 표시와 내려받기에 쓰는 주소. 로그인 쿠키가 함께 가서 방 멤버만 받는다. */
export const chatFileUrl = (messageId: number) => `${import.meta.env.VITE_API_BASE}/api/chat/messages/${messageId}/file`;
export const sendMessage = (roomId: number, body: string) => post<ChatMessage>(`/api/chat/rooms/${roomId}/messages`, { body });
export const analyzeRoom = (roomId: number) =>
  post<components['schemas']['ChatAnalysis']>(`/api/chat/rooms/${roomId}/analyze`);
