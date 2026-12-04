"""일정 추출 정확도, 지시 문구 거르기(m29·m30), 일정 명령의 실제 모델 확인. 일회용 DB와 가상 샘플만 쓴다.

준비:  docker run -d --name ctl-test-db -e POSTGRES_DB=ai_assistant -e POSTGRES_USER=ci \
           -e POSTGRES_PASSWORD=ci-throwaway -p 127.0.0.1:5434:5432 pgvector/pgvector:pg17
       (backend) ./gradlew bootJar
실행:  python -X utf8 scripts/event_eval.py 결과.json

.env의 CLOUD_LLM_* 두 값만 넘긴다. 값은 출력하지 않는다. 구글에는 접속하지 않는다.
메모리를 아끼려고 임베딩(Ollama) 주소는 없는 곳으로 둔다(검색은 이 평가에 쓰지 않는다).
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
WAIT_SECONDS = 2400


def post(path, body=None):
    data = json.dumps(body).encode() if body is not None else b""
    return call(path, data, {"Content-Type": "application/json"})


def rows(sql):
    return [line.split("|") for line in psql(sql).splitlines()]


def main():
    out = pathlib.Path(sys.argv[1]).resolve()
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="event-eval-"))
    assert psql("SELECT to_regclass('documents')") == "", "빈 일회용 DB에서만 실행합니다."
    samples = sorted((ROOT / "sample-data/mail").glob("*.eml")) + sorted((ROOT / "sample-data/kakao").glob("*.txt"))
    with open(ROOT / "sample-data/labels/events.csv", encoding="utf-8-sig", newline="") as f:
        labels = list(csv.DictReader(f))
    report = {}
    extra = dict(cloud_keys(), OLLAMA_BASE_URL="http://127.0.0.1:9")
    process = backend(extra, workdir)
    try:
        ids = {upload(path): path.stem.split("_")[0] for path in samples}
        deadline = time.time() + WAIT_SECONDS
        while time.time() < deadline:
            if psql("SELECT count(*) FROM documents WHERE status IN ('UPLOADED','PROCESSING')") == "0":
                break
            time.sleep(5)

        status = {ids[int(i)]: s for i, s in rows("SELECT id, status FROM documents")}
        report["not_ready"] = sorted(doc for doc, s in status.items() if s != "READY")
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

    for key in ("not_ready", "labels", "extra_events", "injection"):
        print(key, json.dumps(report[key], ensure_ascii=False))
    print("command", report["command"]["status"],
          [s["tool"] for s in report["command"]["plan"].get("steps", [])],
          report["command"].get("result", {}).get("status"), report["command"]["manual_events"])
    print("로그", workdir / "backend.log")


if __name__ == "__main__":
    main()
