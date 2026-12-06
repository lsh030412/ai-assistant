import { useEffect, useState } from 'react';
import { getAutonomy, updateAutonomy, type AutonomyLevel, type AutonomySettings } from '../api/client';
import { APPROVAL_TYPE_LABEL } from './approvalLabels';
import CalendarSettings from './CalendarSettings';
import GmailSettings from './GmailSettings';
import SlackSettings from './SlackSettings';
import ModelModeSettings from './ModelModeSettings';
import './Settings.css';

const KEYS = ['draft', 'receipt', 'task', 'event', 'category', 'googleCalendarWrite'] as const;

const KEY_LABEL = { ...APPROVAL_TYPE_LABEL, googleCalendarWrite: '구글 캘린더 쓰기 (.ics로 가져온 일정)' };

const LEVEL_LABEL: Record<AutonomyLevel, string> = {
  APPROVAL: '승인해야 실행',
  NOTIFY: '실행하고 알림',
  AUTO: '자동 실행',
};

/** 작업 유형별 자율 단계. 바꾸면 이후에 처리하는 문서부터 적용된다. */
export default function Settings() {
  const [settings, setSettings] = useState<AutonomySettings | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let ignore = false;
    getAutonomy().then(
      (loaded) => {
        if (!ignore) setSettings(loaded);
      },
      (failure: unknown) => {
        if (!ignore) setError(`설정을 불러오지 못했습니다: ${failure instanceof Error ? failure.message : String(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, []);

  const change = async (key: (typeof KEYS)[number], level: AutonomyLevel) => {
    setMessage(null);
    setError(null);
    try {
      setSettings(await updateAutonomy({ [key]: level }));
      setMessage('저장했습니다. 이후에 처리하는 문서부터 적용됩니다.');
    } catch (failure) {
      setError(`저장하지 못했습니다: ${failure instanceof Error ? failure.message : String(failure)}`);
    }
  };

  return (
    <>
      <h1>설정</h1>
      <section aria-label="자율 단계" className="settings">
      <h2>자율 단계</h2>
      {!settings && !error && <p role="status">설정을 불러오는 중…</p>}
      {settings &&
        KEYS.map((key) => (
          <p key={key} className="setting-row">
            <label>
              <span>{KEY_LABEL[key]}</span>{' '}
              <select value={settings[key] ?? 'APPROVAL'} onChange={(e) => void change(key, e.target.value as AutonomyLevel)}>
                {Object.entries(LEVEL_LABEL).map(([value, label]) => (
                  <option key={value} value={value}>
                    {label}
                  </option>
                ))}
              </select>
            </label>
          </p>
        ))}
      {settings && KEYS.some((key) => settings[key] === 'AUTO' || settings[key] === 'NOTIFY') && (
        <p role="note">
          자동 실행과 실행하고 알림은 사람이 확인하기 전에 처리됩니다. 승인함의 실행 이력에서 되돌릴 수 있습니다. 경고가 있는
          영수증은 항상 승인을 기다립니다.
        </p>
      )}
      {message && <p role="status">{message}</p>}
      {error && <p role="alert">{error}</p>}
      </section>
      <ModelModeSettings />
      <GmailSettings />
      <SlackSettings />
      <CalendarSettings />
    </>
  );
}
