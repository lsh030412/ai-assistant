"""말투 학습 전후의 초안 수정량 비교(실제 모델). 일회용 DB와 이 파일의 가상 메일만 쓴다.

준비:  docker run -d --name ctl-test-db -e POSTGRES_DB=ai_assistant -e POSTGRES_USER=ci \
           -e POSTGRES_PASSWORD=ci-throwaway -p 127.0.0.1:5434:5432 pgvector/pgvector:pg17
       (backend) ./gradlew bootJar
실행:  python -X utf8 -B scripts/style_eval.py 결과.json

1) 가상 메일 3통을 올려 규칙 없는 초안을 받는다.
2) 학습용 메일 1통의 초안을 정한 말투로 고쳐 승인하고, 생긴 규칙을 모두 켠다.
3) 같은 3통을 다시 올려 초안을 받는다.
수정량은 에이전트가 손으로 쓴 "원하는 답장"까지의 글자 편집 거리다(작을수록 덜 고쳐도 됨).
.env의 CLOUD_LLM_* 두 값만 넘긴다. 값은 출력하지 않는다.
"""
import json
import pathlib
import sys
import tempfile
import time

from rag_eval import backend, call, cloud_keys, psql, stop, upload

HEAD = "담당자님, 안녕하세요. 새봄공방입니다.\n"
TAIL = "\n늘 찾아 주셔서 감사합니다.\n새봄공방 드림"
LEAK = "12월 8일"

TRAIN = ("가람상사", "원목 트레이 단가 문의", "원목 트레이 100개 단가를 알려 주세요.")
TRAIN_EDIT = HEAD + "원목 트레이 단가는 확인해서 " + LEAK + "까지 견적서로 보내드리겠습니다." + TAIL

TESTS = [
    ("가람상사", "도마 재고 문의", "호두나무 도마 재고가 있는지 알려 주세요.",
     HEAD + "호두나무 도마 재고는 확인 후 알려드리겠습니다." + TAIL),
    ("가람상사", "포장 방법 문의", "선물용 개별 포장이 가능한지 알려 주세요.",
     HEAD + "선물용 개별 포장이 가능한지 확인 후 알려드리겠습니다." + TAIL),
    ("나무마루", "카탈로그 요청", "올해 카탈로그를 보내 주실 수 있을까요?",
     HEAD + "카탈로그는 확인 후 보내드리겠습니다." + TAIL),
]


def send(method, path, body=None):
    import urllib.request
    from rag_eval import BASE
    request = urllib.request.Request(BASE + path, data=None if body is None else json.dumps(body).encode(),
                                     headers={"Content-Type": "application/json"}, method=method)
    with urllib.request.urlopen(request, timeout=600) as response:
        return json.loads(response.read() or b"null")


def mail(workdir, name, company, subject, body):
    path = workdir / f"{name}.eml"
    path.write_text(f"From: {company} <buyer@{name}.example>\nTo: owner@saebom.example\nSubject: {subject}\n"
                    "Date: Fri, 04 Dec 2026 10:00:00 +0900\nContent-Type: text/plain; charset=UTF-8\n\n"
                    f"안녕하세요, {company}입니다. {body}\n", encoding="utf-8")
    return path


def draft(path):
    number = upload(path)
    deadline = time.time() + 900
    while time.time() < deadline:
        detail = call(f"/api/documents/{number}")[1]
        if detail["status"] in ("READY", "FAILED"):
            return number, detail.get("draft")
        time.sleep(3)
    sys.exit("처리가 끝나지 않았습니다.")


def distance(a, b):
    row = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        previous, row[0] = row[0], i
        for j, y in enumerate(b, 1):
            previous, row[j] = row[j], min(row[j] + 1, row[j - 1] + 1, previous + (x != y))
    return row[-1]


def main():
    out = pathlib.Path(sys.argv[1]).resolve()
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="style-eval-"))
    assert psql("SELECT to_regclass('documents')") == "", "빈 일회용 DB에서만 실행합니다."
    report = {"tests": []}
    process = backend(dict(cloud_keys(), OLLAMA_BASE_URL="http://127.0.0.1:9"), workdir)
    try:
        paths = [mail(workdir, f"test{n}", c, s, b) for n, (c, s, b, _) in enumerate(TESTS)]
        before = [draft(path)[1] for path in paths]

        number, first = draft(mail(workdir, "train", *TRAIN))
        if not first:
            sys.exit("학습용 메일에 초안이 없습니다: " + str(call(f"/api/documents/{number}")[1].get("failureReason")))
        item = next(i for i in call("/api/approvals?type=draft&status=PENDING")[1]["items"] if i["documentId"] == number)
        send("POST", f"/api/approvals/{item['id']}/edit", {"bodyFinal": TRAIN_EDIT})
        report["train"] = {"draft": first["body"], "edited": TRAIN_EDIT}
        rules = []
        for _ in range(60):
            rules = call("/api/style-rules")[1]["items"]
            if rules:
                break
            time.sleep(3)
        report["rules"] = [{"text": r["text"], "scope": r.get("scope")} for r in rules]
        for rule in rules:
            send("PUT", f"/api/style-rules/{rule['id']}", {"active": True})

        for (company, subject, _, wanted), old, path in zip(TESTS, before, paths):
            new = draft(path)[1]
            entry = {"company": company, "subject": subject, "wanted": wanted}
            for label, value in (("before", old), ("after", new)):
                body = value["body"] if value else ""
                entry[label] = {"body": body, "distance": distance(body, wanted),
                                "rules": len(value.get("appliedStyleRules", [])) if value else 0,
                                "leak": LEAK in body}
            report["tests"].append(entry)
    finally:
        stop(process)
        out.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
