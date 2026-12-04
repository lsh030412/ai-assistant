/** 처리 실패 사유를 쉬운 말로 바꾼다. 모르는 사유는 null(원문을 그대로 보여 준다). */
export function friendlyFailure(reason: string): string | null {
  if (/429|호출 한도/.test(reason)) return 'AI 사용 한도를 넘었어요. 잠시 뒤 다시 처리해 주세요.';
  if (/로컬 모드에서는 이미지/.test(reason))
    return '지금은 이 컴퓨터에서만 처리하는 모드라 사진의 글자를 읽지 않아요. 설정에서 모드를 바꾼 뒤 다시 처리해 주세요.';
  if (/연결(하지 못| 실패|할 수 없)|timed? ?out|시간이 초과/i.test(reason))
    return 'AI 서버에 연결하지 못했어요. 인터넷과 로컬 모델이 켜져 있는지 확인한 뒤 다시 처리해 주세요.';
  return null;
}
