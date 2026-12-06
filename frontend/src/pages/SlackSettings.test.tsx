import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import SlackSettings from './SlackSettings';

beforeEach(() => vi.stubEnv('VITE_API_BASE', 'http://api.test'));

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

function stub(options: { enabled?: boolean; channel?: boolean } = {}) {
  const calls: string[] = [];
  let enabled = options.enabled ?? false;
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof globalThis.fetch>((input, init) => {
      const url = String(input).replace('http://api.test', '');
      calls.push(`${init?.method ?? 'GET'} ${url}`);
      if (url === '/api/slack/status') return Promise.resolve(Response.json({ connected: true, account: 'test' }));
      if (url === '/api/settings/slack' && init?.method === 'PUT') {
        enabled = JSON.parse(String(init.body)).notifyEnabled;
        return Promise.resolve(Response.json({ notifyEnabled: enabled, notifyChannelConfigured: true, inputChannelCount: 1 }));
      }
      if (url === '/api/settings/slack')
        return Promise.resolve(
          Response.json({ notifyEnabled: enabled, notifyChannelConfigured: options.channel ?? true, inputChannelCount: 1 }),
        );
      if (url === '/api/slack/sent')
        return Promise.resolve(
          Response.json({
            items: [{ id: 1, kind: 'ALERT', text: '[마감 임박] 견적 보내기', sentAt: '2026-12-06T10:00:00+09:00', success: true }],
            total: 1,
          }),
        );
      if (url === '/api/slack/sync') return Promise.resolve(Response.json({ fetched: 2, skippedDuplicates: 1 }, { status: 202 }));
      if (url === '/api/slack/test')
        return Promise.resolve(Response.json({ id: 2, kind: 'TEST', text: 'AI 비서 연결 시험', sentAt: '2026-12-06T10:01:00+09:00', success: true }));
      return Promise.resolve(Response.json({}));
    }),
  );
  return calls;
}

it('연결 상태와 보낸 기록의 글 전체를 보여 준다', async () => {
  stub();
  render(<SlackSettings />);

  expect(await screen.findByText(/실시간 연결됨: test/)).toBeTruthy();
  expect(await screen.findByText('[마감 임박] 견적 보내기')).toBeTruthy();
  expect(screen.getByText(/종류·제목·날짜만/)).toBeTruthy();
});

it('가져오기 결과를 알리고, 알림 켜기는 PUT으로 보낸다', async () => {
  const calls = stub();
  render(<SlackSettings />);

  fireEvent.click(await screen.findByRole('button', { name: '지금 가져오기' }));
  expect(await screen.findByText(/새 메시지 2개를 가져왔습니다/)).toBeTruthy();
  fireEvent.click(screen.getByRole('checkbox'));
  expect(await screen.findByText('Slack 알림을 켰습니다.')).toBeTruthy();
  expect(calls).toContain('PUT /api/settings/slack');
});

it('알림 채널이 없으면 보내는 버튼과 켜기가 막힌다', async () => {
  stub({ channel: false });
  render(<SlackSettings />);

  const test = await screen.findByRole('button', { name: '시험 메시지 보내기' });
  expect((test as HTMLButtonElement).disabled).toBe(true);
  expect((screen.getByRole('checkbox') as HTMLInputElement).disabled).toBe(true);
});

it('시험 메시지는 눌렀을 때만 보낸다', async () => {
  const calls = stub();
  render(<SlackSettings />);

  await screen.findByRole('button', { name: '시험 메시지 보내기' });
  expect(calls.some((call) => call.startsWith('POST /api/slack/test'))).toBe(false);
  fireEvent.click(screen.getByRole('button', { name: '시험 메시지 보내기' }));
  expect(await screen.findByText('알림 채널로 시험 메시지를 보냈습니다.')).toBeTruthy();
});
