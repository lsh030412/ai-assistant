import type { StyleRule } from '../api/client';

/** 이 초안을 만들 때 적용한 말투 규칙(그때의 모습) */
export default function AppliedRules({ rules }: { rules?: StyleRule[] | null }) {
  if (!rules?.length) return null;
  return (
    <div className="hint">
      적용된 말투 규칙
      <ul>
        {rules.map((rule) => (
          <li key={rule.id}>
            {rule.text}
            {rule.scope && ` (${rule.scope})`}
          </li>
        ))}
      </ul>
    </div>
  );
}
