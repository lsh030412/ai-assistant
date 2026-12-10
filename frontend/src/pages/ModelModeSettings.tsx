import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { getModelSettings, updateModelSettings, type ModelSettings } from '../api/client';

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

const MODES = [
  { value: 'auto', label: '자동', help: '민감한 자료는 이 컴퓨터의 모델, 나머지는 클라우드(번호·메일 주소를 가려서)' },
  { value: 'cloud', label: '클라우드', help: '모두 클라우드(번호·메일 주소를 가려서)' },
  { value: 'local', label: '로컬', help: '모두 이 컴퓨터의 모델. 영수증 사진은 읽지 않음' },
] as const;

/** 모델 모드. 다음 호출부터 적용된다. */
export default function ModelModeSettings() {
  const [settings, setSettings] = useState<ModelSettings | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let ignore = false;
    getModelSettings().then(
      (loaded) => {
        if (!ignore) setSettings(loaded);
      },
      (failure: unknown) => {
        if (!ignore) setError(`모델 설정을 불러오지 못했습니다: ${text(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, []);

  const change = async (mode: ModelSettings['mode']) => {
    setMessage(null);
    setError(null);
    try {
      setSettings(await updateModelSettings(mode));
      setMessage('저장했습니다. 다음 호출부터 적용됩니다.');
    } catch (failure) {
      setError(`저장하지 못했습니다: ${text(failure)}`);
    }
  };

  if (settings?.cloudEnabled === false) {
    return (
      <section aria-label="모델 모드">
        <h2>AI 모델</h2>
        <p>
          모든 분석을 이 컴퓨터의 모델로만 합니다: {settings.localModel} ({settings.localAvailable ? '사용 가능' : '연결 안 됨'})
        </p>
        <p>
          <Link to="/logs">호출 기록 보기</Link>
        </p>
      </section>
    );
  }

  return (
    <section aria-label="모델 모드">
      <h2>모델 모드</h2>
      {settings &&
        MODES.map((mode) => (
          <p key={mode.value} className="mode-option">
            <label>
              <input
                type="radio"
                name="model-mode"
                checked={settings.mode === mode.value}
                onChange={() => void change(mode.value)}
              />{' '}
              <strong>{mode.label}</strong> — {mode.help}
            </label>
          </p>
        ))}
      {settings && (
        <p>
          로컬 모델: {settings.localModel} ({settings.localAvailable ? '사용 가능' : '연결 안 됨'})
        </p>
      )}
      {settings && !settings.localAvailable && settings.mode !== 'cloud' && (
        <p className="hint">로컬 모델이 안 되면 민감한 자료의 처리는 실패합니다. 클라우드로 대신 보내지 않습니다.</p>
      )}
      <p className="hint">사람 이름과 주소는 가리지 못합니다.</p>
      <p>
        <Link to="/logs">전송 로그 보기</Link>
      </p>
      {message && <p role="status">{message}</p>}
      {error && <p role="alert">{error}</p>}
    </section>
  );
}
