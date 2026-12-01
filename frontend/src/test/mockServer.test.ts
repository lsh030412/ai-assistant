// @vitest-environment node
import { spawn, type ChildProcess } from 'node:child_process';
import { createRequire } from 'node:module';
import { createServer } from 'node:net';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { afterAll, beforeAll, expect, it, vi } from 'vitest';
import { getHealth } from '../api/client';

const require = createRequire(import.meta.url);
const prismPackage = require.resolve('@stoplight/prism-cli/package.json');
const prismBin = join(dirname(prismPackage), require(prismPackage).bin.prism);
const contract = fileURLToPath(new URL('../../../contract/openapi.yaml', import.meta.url));

let prism: ChildProcess;
let base: string;
let log = '';

function freePort() {
  return new Promise<number>((resolve) => {
    const server = createServer().listen(0, '127.0.0.1', () => {
      const { port } = server.address() as { port: number };
      server.close(() => resolve(port));
    });
  });
}

beforeAll(async () => {
  const port = await freePort();
  base = `http://127.0.0.1:${port}`;
  prism = spawn(process.execPath, [prismBin, 'mock', contract, '--host', '127.0.0.1', '--port', `${port}`]);
  prism.stdout?.on('data', (chunk) => (log += chunk));
  prism.stderr?.on('data', (chunk) => (log += chunk));
  await vi.waitFor(() => expect(log).toContain('Prism is listening'), { timeout: 30_000, interval: 100 });
}, 40_000);

afterAll(() => {
  prism?.kill();
  vi.unstubAllEnvs();
});

it('계약에서 생성한 목 서버의 헬스체크를 호출한다', async () => {
  vi.stubEnv('VITE_API_BASE', base);
  await expect(getHealth()).resolves.toEqual({ status: 'UP' });
});

it('목 서버는 개발 서버의 교차 출처 호출을 허용한다', async () => {
  const response = await fetch(`${base}/api/health`, { headers: { Origin: 'http://localhost:5173' } });
  expect(response.headers.get('access-control-allow-origin')).not.toBeNull();
});
