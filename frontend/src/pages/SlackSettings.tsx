import { useCallback, useEffect, useState } from 'react';
import {
  getSlackSettings,
  getSlackStatus,
  listSlackSent,
  sendSlackBriefing,
  sendSlackTest,
  syncSlack,
  updateSlackSettings,
  type IntegrationStatus,
  type SlackSent,
  type SlackSettings as Settings,
} from '../api/client';

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

type Loaded = [IntegrationStatus, Settings, { items: SlackSent[]; total: number }];

const fetchAll = (): Promise<Loaded> => Promise.all([getSlackStatus(), getSlackSettings(), listSlackSent()]);

const KIND_LABEL: Record<SlackSent['kind'], string> = { ALERT: '알림', BRIEFING: '브리핑', TEST: '시험' };

/**
 * Slack 입력 채널 가져오기와 알림 보내기. 입력은 읽기만 한다.
 * 앱이 밖으로 보내는 것은 알림 채널 하나뿐이고, 나간 글 전체를 아래 기록에서 볼 수 있다.
 */
export default function SlackSettings() {
  const [status, setStatus] = useState<IntegrationStatus | null>(null);
  const [settings, setSettings] = useState<Settings | null>(null);
  const [sent, setSent] = useState<SlackSent[]>([]);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const apply = useCallback((loaded: Loaded) => {
    setStatus(loaded[0]);
    setSettings(loaded[1]);
    setSent(loaded[2].items ?? []);
  }, []);

  useEffect(() => {
    let ignore = false;
    fetchAll().then(
      (loaded) => {
        if (!ignore) apply(loaded);
      },
      (failure: unknown) => {
        if (!ignore) setError(`Slack 상태를 불러오지 못했습니다: ${text(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, [apply]);

  const run = async (action: () => Promise<string>, failure: string) => {
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      setMessage(await action());
    } catch (caught) {
      setError(`${failure}: ${text(caught)}`);
    }
    try {
      apply(await fetchAll());
    } catch {
      // 새로 읽지 못해도 위의 결과는 남긴다.
    }
    setBusy(false);
  };

  const sync = () =>
    run(async () => {
      const result = await syncSlack();
      return `새 메시지 ${result.fetched}개를 가져왔습니다. 이미 가져온 ${result.skippedDuplicates}개는 건너뛰었습니다.`;
    }, '가져오지 못했습니다');

  const toggle = (enabled: boolean) =>
    run(async () => {
      await updateSlackSettings(enabled);
      return enabled ? 'Slack 알림을 켰습니다.' : 'Slack 알림을 껐습니다.';
    }, '설정을 바꾸지 못했습니다');

  const test = () =>
    run(async () => {
      await sendSlackTest();
      return '알림 채널로 시험 메시지를 보냈습니다.';
    }, '보내지 못했습니다');

  const briefing = () =>
    run(async () => {
      await sendSlackBriefing();
      return '오늘 브리핑을 알림 채널로 보냈습니다.';
    }, '보내지 못했습니다');

  return (
    <section aria-label="Slack">
      <h2>Slack</h2>
      <p>
        입력 채널의 메시지를 읽어 와 메일처럼 분석합니다(읽기만 하며 Slack에는 쓰지 않습니다). 알림을 켜면 새 알림의
        종류·제목·날짜만 알림 채널 하나로 보냅니다. 메일·영수증 본문은 보내지 않고, 나간 글은 아래 기록에 그대로 남습니다.
        제목은 Slack으로 나가므로 가상 자료에만 쓰세요.
      </p>
      {status && (
        <>
          <p>
            {status.connected ? `실시간 연결됨: ${status.account ?? ''}` : status.account ? `워크스페이스: ${status.account}` : '연결 안 됨'}
            {status.lastSyncAt && ` · 마지막 수신 ${new Date(status.lastSyncAt).toLocaleString('ko-KR')}`}
          </p>
          {status.message && <p>{status.message}</p>}
        </>
      )}
      {settings && (
        <>
          <p>
            입력 채널 {settings.inputChannelCount ?? 0}개 · 알림 채널 {settings.notifyChannelConfigured ? '설정됨' : '설정 안 됨'}
          </p>
          <p>
            <label>
              <input
                type="checkbox"
                checked={settings.notifyEnabled}
                disabled={busy || !settings.notifyChannelConfigured}
                onChange={(event) => void toggle(event.target.checked)}
              />{' '}
              새 알림을 Slack으로 보내기
            </label>
          </p>
          <p>
            <button type="button" disabled={busy} onClick={() => void sync()}>
              지금 가져오기
            </button>{' '}
            <button type="button" disabled={busy || !settings.notifyChannelConfigured} onClick={() => void test()}>
              시험 메시지 보내기
            </button>{' '}
            <button type="button" disabled={busy || !settings.notifyChannelConfigured} onClick={() => void briefing()}>
              오늘 브리핑 보내기
            </button>
          </p>
        </>
      )}
      {message && <p role="status">{message}</p>}
      {error && <p role="alert">{error}</p>}
      <h3>Slack으로 보낸 기록</h3>
      {sent.length === 0 ? (
        <p>아직 보낸 것이 없습니다.</p>
      ) : (
        <ul>
          {sent.map((item) => (
            <li key={item.id}>
              <strong>{KIND_LABEL[item.kind]}</strong> · {new Date(item.sentAt).toLocaleString('ko-KR')}
              {item.success === false && ' · 보내지 못함'}
              <br />
              <span style={{ whiteSpace: 'pre-wrap' }}>{item.text}</span>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
