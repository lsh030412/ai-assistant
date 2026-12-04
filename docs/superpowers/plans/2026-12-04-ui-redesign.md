# 화면 새 단장 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. 단계는 체크박스로 적는다. 한 에이전트가 CTL에서 직접 만든다(서브에이전트를 쓰지 않음).

**Goal:** 모든 화면에 같은 디자인을 입히고 홈·경비 화면을 더한다.

**Architecture:** 공통 CSS(`src/styles/`)와 왼쪽 메뉴 틀(`App.tsx`)을 먼저 만들고, 화면은 기존 컴포넌트를 유지한 채 마크업과 문구를 바꾼다. 데이터는 기존 API만 쓴다.

**Tech Stack:** React 19, react-router, 순수 CSS, lucide-react 1.76.0, Vitest + Testing Library.

**Spec:** `docs/superpowers/specs/2026-12-04-ui-redesign-design.md`

## Global Constraints
- 백엔드·계약 변경 없음. 새 패키지 없음(lucide-react만).
- 문구는 한국어 "~해요"체, 앱 이름 "AI 업무 비서". 이모지를 쓰지 않는다.
- 색: `#f2f4f6` `#ffffff` `#191f28` `#6b7684` `#3182f6` `#f04452` `#03b26c` `#f59f00`. 카드 20px, 버튼·입력 12px, 버튼 높이 44px 이상, 초점 테두리 표시, 색만으로 상태를 알리지 않음.
- 860px 이하에서 메뉴는 아래 탭 줄. 발송·초대 버튼을 만들지 않는다.
- 기존 테스트가 지키는 동작(근거 표시, 확인 필요, 승인 절차, 오류+다시 시도)은 그대로.

## Review Focus
1. 홈의 한 API만 실패 → 나머지 카드는 보이고, 실패한 곳은 0이 아니라 "불러오지 못했어요".
2. 승인 대기·거절된 AI 일정, 등록 전 영수증 → 홈 숫자에 넣지 않는다.
3. 날짜 없는 영수증, 합계 없는 영수증 → 합계가 NaN이 되지 않는다.
4. 긴 제목·파일 이름, 좁은 화면 → 가로 스크롤이 생기지 않는다.
5. 서버가 꺼진 상태 → 모든 화면에 이유와 다시 시도.

---

### Task 1: 공통 모양과 메뉴 틀 (PR 1)
**Files:** Create `frontend/src/styles/{tokens,base,shell}.css`, `frontend/src/pages/SubTabs.tsx`; Modify `App.tsx`, `App.test.tsx`, 각 화면의 `<h1>`, `DocumentDetail.tsx`의 돌아가기 링크, `index.html`의 제목.
**Interfaces:** CSS 클래스 `.card .chip .chip-{blue,red,green,amber,gray} .btn-primary .hint .empty .page-head`. 주소 `/`(홈) `/inbox`(받은 자료).
- [x] App 테스트를 새 제목(받은 자료·승인·물어보기·일 맡기기·일정·알림·설정)과 메뉴 6개(홈·받은 자료·승인·일정·물어보기·설정, 경비는 Task 3)로 바꾸고 실패 확인
- [x] 구현, 전체 테스트 통과, 커밋

### Task 2: 홈 화면 (PR 1)
**Files:** Create `pages/Home.tsx`, `pages/Home.test.tsx`, `pages/homeSummary.ts`, `pages/UploadBox.tsx`, `styles/home.css`; Modify `pages/Inbox.tsx`(올리기를 UploadBox로).
**Interfaces:** `monthExpense(receipts: Receipt[], month: string): {total: number; count: number}`(REGISTERED만), `todaysEvents(events: CalendarEvent[], day: string): CalendarEvent[]`(PENDING·REJECTED 제외), `<UploadBox onUploaded={() => void} />`.
- [x] 테스트 먼저: 대기 승인 수, 이번 달 등록 영수증 합계, 오늘 일정 수, 먼저 할 일 최대 5건, 한 API 실패, 빈 상태
- [x] 구현, 테스트·린트·빌드, 커밋
- [x] 가상 데이터로 1280·390 폭 캡처 확인, PR

### Task 3: 받은 자료·문서 상세·승인·영수증·실패 안내 (PR 2)
**Files:** `Inbox`, `DocumentDetail`, `Approvals`, `ApprovalCard`, `ReceiptCard`, 새 `pages/failureMessage.ts`.
**Interfaces:** `friendlyFailure(reason: string): string | null` — 429/한도, OCR 로컬 모드, 연결 실패를 쉬운 말로. 모르면 null(원문 그대로).
- [x] 테스트 먼저(friendlyFailure, 원문 접어 보기, 영수증 사진·값 나란히, "품목 합과 합계가 같아요")
- [x] 구현, 확인, 캡처, PR

### Task 4: 경비·일정·물어보기·알림·설정 (PR 3)
**Files:** 새 `pages/Expenses.tsx`·테스트, `Calendar`, `Ask`, `Agent`, `Alerts`, `Settings` 묶음, `Style`, `Logs`; `App`에 `/expenses`.
- [x] 경비 테스트 먼저(월 바꾸기, 합계·건수, 확인 대기 따로, "날짜 없음")
- [x] 구현, 확인, 캡처, PR
- [ ] `docs/PROGRESS.md` 갱신(병합 뒤)
