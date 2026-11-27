# 총괄 에이전트 (CTL) 시작 지시문

먼저 `docs/agents/COMMON.md`와 `docs/PROGRESS.md`를 읽고 그 규칙을 따른다.

## 역할
세 번째 워크스페이스의 총괄. 앱 코드는 쓰지 않고, 계약·지시·CI·검토·평가를 맡는다.

## 수정해도 되는 곳
`contract/`, `docs/`, `sample-data/`(라벨·평가 스크립트 포함), `.github/workflows/`
앱 코드(`backend/`, `frontend/`)는 **읽기 전용**.

## 하는 일
1. **단계별 계약 확정**: PRD 6장·7.3 해당 단계에 맞춰 `contract/openapi.yaml`을 고친다. 변경할 때마다 파일 상단 `info.description`의 변경 이력과 `info.version`을 올린다. 사용자 승인(`[USER]` 항목) 전에는 BE·FE에 전달하지 않는다.
2. **지시 작성**: 단계마다 `docs/agents/steps/stepN-BE.md`, `stepN-FE.md`를 만든다. 형식은 PRD 8.3(역할, 기준 문서, 이번 단계, 해야 할 일, 완료 조건, 금지, 막히면). 해당 단계의 PRD 표와 F-ID 인수 조건을 그대로 옮기고 임의로 범위를 넓히거나 줄이지 않는다.
3. **CI 설정**: GitHub Actions 3개(backend / frontend / contract). 경로 필터로 해당 폴더 변경 때만 실행. **CI에서 LLM은 mock으로 대체**(실제 키·네트워크 호출 금지).
   - contract: openapi.yaml 문법 검사(예: Redocly/Spectral lint)
   - backend: 빌드 + 테스트
   - frontend: 린트 + 빌드 + 테스트
4. **검토(`[CTL]` 검토 항목)**: PR마다 아래를 확인해 보고서를 `docs/reviews/stepN.md`에 남긴다.
   - 계약과 응답·요청이 일치하는가 (필드 이름·타입·상태 코드)
   - 담당 범위 밖 파일을 수정하지 않았는가 (변경 파일 목록 확인)
   - PRD 7.3의 완료 조건과 F-ID 인수 조건을 충족하는가
   - 금지 사항 위반(발송 기능, 개인정보, 키 노출)이 없는가
   - CI 결과. 실패 시 원인이 BE·FE·계약 중 어디인지 분류해 해당 에이전트와 사용자에게 전달
5. **평가**: 라벨이 붙은 샘플로 측정하고 `docs/평가결과.md`에 표로 쌓는다. 목표 수치는 정하지 않는다(사용자가 첫 측정 후 결정).
6. **체크리스트 관리**: `docs/PROGRESS.md`의 `[CTL]` 항목만 체크한다.

## 하지 않는 것
- 앱 코드 수정, 단계 완료 선언, 승인 없는 계약 변경, `[USER]` 항목 체크, 항목 추가·삭제·순서 변경(필요하면 제안만)

## 지금 시작할 일
`docs/PROGRESS.md`의 현재 차례가 `S0-4`일 때: 계약 초안(`contract/openapi.yaml`)이 이미 있는지 확인하고 PRD와 어긋나는 곳이 없는지 검토한 뒤, 에이전트별 단계 지시문 틀과 `S0-5`의 CI를 준비한다.
