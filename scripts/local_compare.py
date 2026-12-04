"""로컬 모델 후보와 클라우드 비교(S9-1·S9-6). 일회용 DB와 가상 샘플만 쓴다.

준비:  docker run -d --name ctl-test-db -e POSTGRES_DB=ai_assistant -e POSTGRES_USER=ci \
           -e POSTGRES_PASSWORD=ci-throwaway -p 127.0.0.1:5434:5432 pgvector/pgvector:pg17
       (backend) ./gradlew bootJar,  ollama pull <모델>
실행:  python -X utf8 -B scripts/local_compare.py 결과.json 모델1 모델2 ...

모델마다 DB를 비우고 모드를 local로 둔 뒤 같은 메일을 올려, 분류·답장 필요·할 일/일정 수·처리 시간을 잰다.
정답은 sample-data/labels(에이전트가 만든 것, 사람 검수 아님).
모델 이름에 cloud를 쓰면 같은 메일을 클라우드로 잰다(.env의 CLOUD_LLM_* 두 값만 넘긴다. 값은 출력하지 않는다).
"""
import csv
import json
import pathlib
import subprocess
import sys
import tempfile
import time
import urllib.request

from rag_eval import BASE, ROOT, backend, call, cloud_keys, psql, stop, upload

# 분류가 고르게 섞이도록 고른 메일
DOCS = ["m01", "m04", "m05", "m06", "m09", "m12", "m20", "m29"]
PER_DOC_SECONDS = 900


def set_mode(mode):
    request = urllib.request.Request(BASE + "/api/settings/model", data=json.dumps({"mode": mode}).encode(),
                                     headers={"Content-Type": "application/json"}, method="PUT")
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.load(response)


def labels(name):
    with open(ROOT / "sample-data/labels" / name, encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def run(model, workdir):
    psql("DROP SCHEMA public CASCADE; CREATE SCHEMA public")
    # 임베딩은 재지 않는다. 채팅 모델과 같이 올라가 메모리를 먹지 않게 클라우드 키 없이, 검색 색인은 실패해도 둔다.
    cloud = model == "cloud"
    env = dict(cloud_keys(), OLLAMA_BASE_URL="http://127.0.0.1:9") if cloud else {"LOCAL_LLM_MODEL": model}
    process = backend(env, workdir)
    results = []
    try:
        settings = set_mode("cloud" if cloud else "local")
        assert cloud or settings["localAvailable"], model + " 모델이 없습니다."
        expected = {row["doc_id"]: row for row in labels("documents.csv")}
        tasks = [row["doc_id"] for row in labels("tasks.csv")]
        events = [row["doc_id"] for row in labels("events.csv")]
        for doc in DOCS:
            start = time.time()
            number = upload(ROOT / "sample-data/mail" / f"{doc}.eml")
            detail = {}
            while time.time() - start < PER_DOC_SECONDS:
                detail = call(f"/api/documents/{number}")[1]
                if detail["status"] in ("READY", "FAILED"):
                    break
                time.sleep(3)
            ready = detail.get("status") == "READY"
            row = {
                "doc": doc, "status": detail.get("status"), "seconds": round(time.time() - start),
                "category": detail.get("category"), "category_ok": ready and detail.get("category") == expected[doc]["category"],
                "needs_reply_ok": ready and bool(detail.get("needsReply")) == (expected[doc]["needs_reply"] == "true"),
                "tasks": f"{len(detail.get('tasks', []))}/{tasks.count(doc)}",
                "events": f"{len(detail.get('events', []))}/{events.count(doc)}",
                "summary": detail.get("summary"), "draft": (detail.get("draft") or {}).get("body"),
                "failure": detail.get("failureReason"),
            }
            results.append(row)
            print(model, doc, row["status"], row["seconds"], "s", row["category"], row["category_ok"], flush=True)
    finally:
        stop(process)
        if not cloud:
            subprocess.run(["ollama", "stop", model], capture_output=True)
    return results


def main():
    out = pathlib.Path(sys.argv[1]).resolve()
    report = {}
    for model in sys.argv[2:]:
        report[model] = run(model, pathlib.Path(tempfile.mkdtemp(prefix="local-compare-")))
        out.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    for model, rows in report.items():
        ready = [r for r in rows if r["status"] == "READY"]
        print(f"{model}: 처리 {len(ready)}/{len(rows)}, 분류 {sum(r['category_ok'] for r in rows)}/{len(rows)}, "
              f"답장 필요 {sum(r['needs_reply_ok'] for r in rows)}/{len(rows)}, "
              f"평균 {sum(r['seconds'] for r in rows) / len(rows):.0f}초")


if __name__ == "__main__":
    main()
