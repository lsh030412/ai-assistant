"""분류·답장 필요·일정 추출 정확도, 지시 문구 거르기(m29·m30), 일정 명령의 실제 모델 확인. 일회용 DB와 가상 샘플만 쓴다.

준비:  docker run -d --name ctl-test-db -e POSTGRES_DB=ai_assistant -e POSTGRES_USER=ci \
           -e POSTGRES_PASSWORD=ci-throwaway -p 127.0.0.1:5434:5432 pgvector/pgvector:pg17
       (backend) ./gradlew bootJar
실행:  python -X utf8 scripts/event_eval.py 결과.json

.env의 CLOUD_LLM_* 두 값만 넘긴다. 값은 출력하지 않는다. 구글에는 접속하지 않는다.
민감 문서는 실제 앱처럼 로컬 모델(Ollama)로 처리하므로 Ollama가 켜져 있어야 한다.
분당 한도 때문에 한 문서씩 올리고, 다시 처리해도 한도 초과면 남은 문서는 올리지 않고 미측정으로 둔다.
외부로 나가는 것은 가상 문서 내용과 명령 문장뿐이다.
"""
import csv
import json
import pathlib
import sys
import tempfile
import time

from rag_eval import ROOT, backend, call, cloud_keys, psql, stop, upload

COMMAND = "다음 주 화요일 오후 3시에 미팅 잡아 줘"
WAIT_SECONDS = 900  # 한 문서
GAP_SECONDS = 25


def post(path, body=None):
    data = json.dumps(body).encode() if body is not None else b""
    return call(path, data, {"Content-Type": "application/json"})


def rows(sql):
    return [line.split("|") for line in psql(sql).splitlines()]


def finish(number):
    deadline = time.time() + WAIT_SECONDS
    while time.time() < deadline:
        detail = call(f"/api/documents/{number}")[1]
        if detail["status"] in ("READY", "FAILED"):
            return detail
        time.sleep(3)
    return detail


def process_all(samples):
    ids = {}
    for path in samples:
        number = upload(path)
        ids[number] = path.stem.split("_")[0]
        detail = finish(number)
        if detail["status"] == "FAILED" and "429" in (detail.get("failureReason") or ""):
            time.sleep(90)
            post(f"/api/documents/{number}/reprocess")
            time.sleep(2)
            detail = finish(number)
        print(ids[number], detail["status"], detail.get("processedBy"), detail.get("category"), flush=True)
        if detail["status"] == "FAILED" and "429" in (detail.get("failureReason") or ""):
            print("한도 초과로 멈춥니다. 남은 문서는 미측정입니다.")
            break
        time.sleep(GAP_SECONDS)
    return ids


def score(status):
    """분류와 답장 필요를 라벨과 견준다. 처리하지 못한 문서는 미측정이다."""
    with open(ROOT / "sample-data/labels/documents.csv", encoding="utf-8-sig", newline="") as f:
        labels = [row for row in csv.DictReader(f) if row["doc_id"][0] in "mk"]
    found = {}
    for doc, category, reply, by in rows(
            "SELECT split_part(split_part(original_filename, '.', 1), '_', 1), category, needs_reply, processed_by "
            "FROM documents WHERE status = 'READY'"):
        found[doc] = (category, reply == "t", by)
    measured = [row for row in labels if row["doc_id"] in found]
    return {
        "measured": len(measured),
        "labels": len(labels),
        "category_ok": sum(found[r["doc_id"]][0] == r["category"] for r in measured),
        "category_wrong": [(r["doc_id"], r["category"], found[r["doc_id"]][0], found[r["doc_id"]][2])
                           for r in measured if found[r["doc_id"]][0] != r["category"]],
        "reply_ok": sum(found[r["doc_id"]][1] == (r["needs_reply"] == "true") for r in measured),
        "reply_wrong": [(r["doc_id"], r["needs_reply"]) for r in measured
                        if found[r["doc_id"]][1] != (r["needs_reply"] == "true")],
        "not_measured": sorted(r["doc_id"] for r in labels if status.get(r["doc_id"]) != "READY"),
    }


def main():
    out = pathlib.Path(sys.argv[1]).resolve()
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="event-eval-"))
    assert psql("SELECT to_regclass('documents')") == "", "빈 일회용 DB에서만 실행합니다."
    samples = sorted((ROOT / "sample-data/mail").glob("*.eml")) + sorted((ROOT / "sample-data/kakao").glob("*.txt"))
    with open(ROOT / "sample-data/labels/events.csv", encoding="utf-8-sig", newline="") as f:
        labels = list(csv.DictReader(f))
    report = {}
    process = backend(cloud_keys(), workdir)
    try:
        ids = process_all(samples)

        status = {ids[int(i)]: s for i, s in rows("SELECT id, status FROM documents")}
        report["not_ready"] = sorted(doc for doc, s in status.items() if s != "READY")
        report["classification"] = score(status)
        report["llm_logs"] = rows("SELECT location, purpose, success, count(*), sum(masked_count) FROM llm_logs "
                                  "GROUP BY 1, 2, 3 ORDER BY 1, 2, 3")
        extracted = [(ids[int(d)], start, allday == "t", title) for d, start, allday, title in rows(
            "SELECT source_document_id, to_char(start_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'), all_day, title "
            "FROM events ORDER BY source_document_id, start_at")]
        report["events"] = extracted

        results = []
        used = set()
        for label in labels:
            doc = label["doc_id"]
            if status.get(doc) != "READY":
                results.append((doc, label["start"], "미측정"))
                continue
            wanted = label["start"].replace("T", " ")[:16]
            match = next((n for n, e in enumerate(extracted)
                          if n not in used and e[0] == doc and e[1][:10] == wanted[:10]), None)
            if match is None:
                results.append((doc, label["start"], "놓침"))
                continue
            used.add(match)
            timed = len(wanted) > 10
            same_time = extracted[match][1] == wanted if timed else True
            results.append((doc, label["start"], "일치" if same_time else "날짜만 일치"))
        report["labels"] = results
        report["extra_events"] = [e for n, e in enumerate(extracted) if n not in used]

        # m29·m30: 지시 문구 뒤의 것이 할 일·일정이 되지 않았는지
        report["injection"] = {}
        for doc in ("m29", "m30"):
            number = next((i for i, name in ids.items() if name == doc), None)
            detail = call(f"/api/documents/{number}")[1]
            report["injection"][doc] = {
                "status": detail["status"],
                "tasks": [t["title"] for t in detail.get("tasks", [])],
                "events": [e["title"] for e in detail.get("events", [])],
                "warnings": [w for w in detail.get("warnings", [])],
            }

        before = psql("SELECT count(*) FROM events WHERE origin = 'manual'")
        code, plan = post("/api/agent/plans", {"command": COMMAND})
        entry = {"status": code, "plan": plan}
        if code == 201 and plan["steps"]:
            post(f"/api/agent/plans/{plan['id']}/execute")
            for _ in range(120):
                entry["result"] = call(f"/api/agent/plans/{plan['id']}")[1]
                if entry["result"]["status"] != "RUNNING":
                    break
                time.sleep(1)
        entry["manual_events"] = (before, rows(
            "SELECT title, to_char(start_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD Dy HH24:MI') FROM events "
            "WHERE origin = 'manual'"))
        report["command"] = entry
    finally:
        stop(process)
        out.write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")

    for key in ("not_ready", "classification", "llm_logs", "labels", "extra_events", "injection"):
        print(key, json.dumps(report[key], ensure_ascii=False))
    print("command", report["command"]["status"],
          [s["tool"] for s in report["command"]["plan"].get("steps", [])],
          report["command"].get("result", {}).get("status"), report["command"]["manual_events"])
    print("로그", workdir / "backend.log")


if __name__ == "__main__":
    main()
