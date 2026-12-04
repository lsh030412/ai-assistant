import { expect, it } from 'vitest';
import { friendlyFailure } from './failureMessage';

it('한도 초과와 로컬 모드 사유는 쉬운 말로 바꾸고, 모르는 사유는 바꾸지 않는다', () => {
  expect(friendlyFailure('클라우드 LLM 호출 한도를 넘었습니다(HTTP 429).')).toContain('AI 사용 한도');
  expect(friendlyFailure('로컬 모드에서는 이미지 글자를 읽지 않습니다(외부 OCR을 쓰기 때문).')).toContain('모드');
  expect(friendlyFailure('암호가 걸린 PDF입니다.')).toBeNull();
});
