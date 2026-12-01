import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, getHealth } from './client';

// 테스트용 가짜 주소. 실제 백엔드를 호출하지 않는다.
const BASE = 'http://api.test';

function stubFetch(response: Response) {
  const fetchMock = vi.fn().mockResolvedValue(response);
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

afterEach(() => {
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

describe('API 클라이언트', () => {
  it.each([BASE, `${BASE}/`])('VITE_API_BASE(%s) 뒤에 계약 경로를 붙여 호출한다', async (base) => {
    vi.stubEnv('VITE_API_BASE', base);
    const fetchMock = stubFetch(Response.json({ status: 'UP' }));

    await expect(getHealth()).resolves.toEqual({ status: 'UP' });
    expect(fetchMock.mock.calls[0][0]).toBe(`${BASE}/api/health`);
  });

  it('VITE_API_BASE가 없으면 기본 주소로 넘어가지 않고 실패한다', async () => {
    vi.stubEnv('VITE_API_BASE', '');
    const fetchMock = stubFetch(Response.json({ status: 'UP' }));

    await expect(getHealth()).rejects.toThrow('VITE_API_BASE');
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('계약의 오류 응답은 code와 message를 담은 ApiError가 된다', async () => {
    vi.stubEnv('VITE_API_BASE', BASE);
    stubFetch(Response.json({ code: 'DB_DOWN', message: 'DB 연결 실패' }, { status: 503 }));

    const error = await getHealth().catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 503, code: 'DB_DOWN', message: 'DB 연결 실패' });
  });

  it('JSON이 아닌 오류 응답도 상태 코드를 담은 ApiError가 된다', async () => {
    vi.stubEnv('VITE_API_BASE', BASE);
    stubFetch(new Response('Bad Gateway', { status: 502 }));

    await expect(getHealth()).rejects.toMatchObject({ status: 502, message: 'HTTP 502' });
  });
});
