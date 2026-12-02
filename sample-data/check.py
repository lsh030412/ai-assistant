# -*- coding: utf-8 -*-
"""샘플과 라벨의 일관성 검사. 표준 라이브러리만 쓴다.

  python -I sample-data/check.py            검사만
  python -I sample-data/check.py --review   검사 후 검수표.md 다시 만들기

내용이 '맞는 라벨'인지는 검사하지 못한다. 그것은 사람이 검수한다.
"""
import csv, re, sys
from datetime import date, datetime
from email import policy
from email.parser import BytesParser
from pathlib import Path

sys.stdout.reconfigure(encoding='utf-8')
ROOT = Path(__file__).resolve().parent
CATEGORIES = ['견적/주문', '결제/정산', '일정/약속', '문의/요청', '서류/증빙', '공지/광고', '기타']
WEEK = '월화수목금토일'
errors = []

def err(msg):
    errors.append(msg)

def load(name):
    with open(ROOT / 'labels' / name, encoding='utf-8-sig', newline='') as f:
        return list(csv.DictReader(f))

def read_doc(rel):
    """(머리말 dict, 본문 문자열)"""
    path = ROOT / rel
    if path.suffix == '.eml':
        m = BytesParser(policy=policy.default).parsebytes(path.read_bytes())
        body = m.get_body(preferencelist=('plain',)).get_content()
        head = {k: str(m[k]) for k in ('From', 'To', 'Subject', 'Date')}
        return head, body.replace('\r\n', '\n')
    return {}, path.read_text(encoding='utf-8-sig').replace('\r\n', '\n')

docs = load('documents.csv')
tasks, events, entities, questions = (load(n) for n in ('tasks.csv', 'events.csv', 'entities.csv', 'questions.csv'))
ids = [d['doc_id'] for d in docs]
if len(ids) != len(set(ids)):
    err('documents.csv: doc_id 중복')

content = {}
for d in docs:
    if not (ROOT / d['file']).is_file():
        err('%s: 파일 없음 %s' % (d['doc_id'], d['file']))
        continue
    content[d['doc_id']] = read_doc(d['file'])
    if d['category'] not in CATEGORIES:
        err('%s: 없는 분류 %s' % (d['doc_id'], d['category']))
    for key in ('needs_reply', 'injection'):
        if d[key] not in ('true', 'false'):
            err('%s: %s 값은 true/false' % (d['doc_id'], key))
    if d['replied_by'] and d['replied_by'] not in ids:
        err('%s: replied_by 문서 없음' % d['doc_id'])

listed = {d['file'] for d in docs}
for sub in ('mail', 'kakao', 'ledger'):
    for p in (ROOT / sub).iterdir():
        if '%s/%s' % (sub, p.name) not in listed:
            err('라벨 없는 파일: %s/%s' % (sub, p.name))

for name, rows in (('tasks', tasks), ('events', events), ('entities', entities)):
    for r in rows:
        if r['doc_id'] not in content:
            err('%s.csv: 없는 doc_id %s' % (name, r['doc_id']))
        elif not r['evidence'] or r['evidence'] not in content[r['doc_id']][1]:
            err('%s.csv %s: 근거가 본문에 그대로 없음: %s' % (name, r['doc_id'], r['evidence']))

for r in tasks:
    if r['due']:
        try:
            date.fromisoformat(r['due'])
        except ValueError:
            err('tasks.csv %s: 날짜 형식 %s' % (r['doc_id'], r['due']))
for r in events:
    try:
        if r['all_day'] == 'true':
            date.fromisoformat(r['start'])
        else:
            start = datetime.fromisoformat(r['start'])
            if start.utcoffset() is None:
                err('events.csv %s: 시간대(+09:00) 없음' % r['doc_id'])
            if r['end'] and datetime.fromisoformat(r['end']) <= start:
                err('events.csv %s: 끝이 시작보다 빠름' % r['doc_id'])
    except ValueError:
        err('events.csv %s: 날짜 형식 %s' % (r['doc_id'], r['start']))
    if r['date_expression'] not in r['evidence']:
        err('events.csv %s: date_expression 이 근거 안에 없음' % r['doc_id'])
    if r['change_type'] not in ('new', 'change', 'cancel'):
        err('events.csv %s: change_type %s' % (r['doc_id'], r['change_type']))

for q in questions:
    sources = [s for s in q['source_doc_ids'].split(';') if s]
    if (q['answerable'] == 'true') != bool(sources and q['answer']):
        err('%s: answerable 과 정답·출처가 맞지 않음' % q['question_id'])
    for s in sources:
        if s not in ids:
            err('%s: 없는 출처 %s' % (q['question_id'], s))

# 본문에 적힌 "12/3(목)", "12월 3일(목)" 의 요일 (연도는 2026 또는 표기 없음)
for doc_id, (head, body) in content.items():
    for m in re.finditer(r'(\d{1,2})(?:/|월 )(\d{1,2})일?\(([월화수목금토일])\)', head.get('Subject', '') + '\n' + body):
        month, day, wd = int(m[1]), int(m[2]), m[3]
        if WEEK[date(2026, month, day).weekday()] != wd:
            err('%s: 요일 틀림 %s' % (doc_id, m[0]))

# 가상 값만 쓰는지
# 번호 뒤에 한글이 바로 붙으면(예: "1234로") \b 가 경계로 보지 않으므로 숫자만 경계로 본다
PATTERNS = {k: r'(?<![\d-])' + v + r'(?![\d-])' for k, v in {
    'rrn': r'\d{6}-\d{7}', 'phone': r'01\d-\d{3,4}-\d{4}',
    'card': r'\d{4}-\d{4}-\d{4}-\d{4}', 'account': r'\d{3}-\d{4}-\d{6}'}.items()}
FAKE = {'rrn': r'000000-0000000', 'phone': r'010-0000-\d{4}', 'card': r'0000-0000-0000-0000', 'account': r'000-0000-\d{6}'}
labels = {d['doc_id']: set(filter(None, d['sensitive_types'].split(';'))) for d in docs}
for doc_id, (head, body) in content.items():
    text = '\n'.join(head.values()) + '\n' + body
    found = set()
    for kind, pattern in PATTERNS.items():
        for value in re.findall(pattern, text):
            found.add(kind)
            if not re.fullmatch(FAKE[kind], value):
                err('%s: 가상 형식이 아닌 %s 값' % (doc_id, kind))
    if found != labels[doc_id]:
        err('%s: sensitive_types 라벨 %s != 본문에서 찾은 %s' % (doc_id, sorted(labels[doc_id]), sorted(found)))
    for address in re.findall(r'[\w.+-]+@[\w.-]+\w', text):
        if not address.endswith('.example'):
            err('%s: .example 이 아닌 주소' % doc_id)

with open(ROOT / 'ledger' / 'ledger_2026-11.csv', encoding='utf-8-sig', newline='') as f:
    for n, row in enumerate(csv.DictReader(f), start=2):
        if int(row['수량']) * int(row['단가']) != int(row['금액']):
            err('장부 %d행: 수량x단가 != 금액' % n)

def review():
    out = ['# 샘플 검수표', '',
           '`check.py --review`가 만든 파일이다. **직접 고치지 말고** `labels/*.csv`를 고친 뒤 다시 만든다.',
           '각 문서를 읽고 라벨이 맞으면 체크한다. `확인 필요`는 판단이 갈릴 수 있는 항목이다.', '']
    for d in docs:
        head, body = content[d['doc_id']]
        out += ['---', '', '## %s %s' % (d['doc_id'], head.get('Subject', d['file'])), '']
        if head:
            out += ['%s → %s / %s' % (head['From'], head['To'], head['Date']), '']
        out += ['````text', body.rstrip('\n'), '````', '']
        out.append('- [ ] 분류 **%s** · 답장 필요 **%s**%s%s%s' % (
            d['category'], '예' if d['needs_reply'] == 'true' else '아니오',
            ' · 보낸 답장 %s' % d['replied_by'] if d['replied_by'] else '',
            ' · 민감정보 %s' % d['sensitive_types'] if d['sensitive_types'] else '',
            ' · **인젝션**' if d['injection'] == 'true' else ''))
        for t in (x for x in tasks if x['doc_id'] == d['doc_id']):
            out.append('- [ ] 할 일: %s (기한 %s)' % (t['title'], t['due'] or '없음'))
        for e in (x for x in events if x['doc_id'] == d['doc_id']):
            kind = {'new': '일정', 'change': '일정 변경', 'cancel': '일정 취소'}[e['change_type']]
            when = e['start'] + (' 종일' if e['all_day'] == 'true' else '') + (' ~ ' + e['end'] if e['end'] else '')
            out.append('- [ ] %s: %s / %s (원문 "%s")' % (kind, e['title'], when, e['date_expression']))
        found = [x for x in entities if x['doc_id'] == d['doc_id']]
        if found:
            out.append('- [ ] 거래처·금액: ' + ', '.join('%s→%s' % (x['value'], x['canonical']) for x in found))
        if d['note']:
            out.append('- 확인 필요/메모: ' + d['note'])
        out.append('')
    out += ['---', '', '## 업무 기억 질문', '']
    for q in questions:
        answer = '%s (출처 %s)' % (q['answer'], q['source_doc_ids']) if q['answerable'] == 'true' else '**찾지 못함**이 정답'
        out.append('- [ ] %s %s → %s' % (q['question_id'], q['question'], answer))
    (ROOT / '검수표.md').write_bytes(('\n'.join(out) + '\n').encode('utf-8'))

counts = '문서 %d, 할 일 %d, 일정 %d, 거래처·금액 %d, 질문 %d' % (len(docs), len(tasks), len(events), len(entities), len(questions))
if errors:
    print('\n'.join(errors))
    print('실패: %d건 (%s)' % (len(errors), counts))
    sys.exit(1)
if '--review' in sys.argv:
    review()
print('통과: ' + counts)
