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

async function getJson<T>(path: keyof paths): Promise<T> {
  const response = await fetch(`${apiBase()}${path}`, { headers: { Accept: 'application/json' } });
  if (!response.ok) {
    const body = (await response.json().catch(() => null)) as ErrorBody | null;
    throw new ApiError(response.status, body);
  }
  return (await response.json()) as T;
}

export const getHealth = () => getJson<Health>('/api/health');
