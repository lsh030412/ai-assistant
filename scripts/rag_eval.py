"""업무 기억 질문의 정답률·출처 정확도 측정. 일회용 DB와 가상 샘플만 쓴다.

준비:  docker run -d --name ctl-test-db -e POSTGRES_DB=ai_assistant -e POSTGRES_USER=ci \
           -e POSTGRES_PASSWORD=ci-throwaway -p 127.0.0.1:5434:5432 pgvector/pgvector:pg17
       (backend) ./gradlew bootJar
실행:  python -X utf8 scripts/rag_eval.py 결과.json

1) 모델 키 없이 백엔드를 띄워 샘플 33개를 올린다(원문 읽기까지만 하고 분석은 실패). 그 문서를 READY로 바꾼다.
2) .env의 CLOUD_LLM_* 두 값만 넘겨 다시 띄우고 질문 16개를 묻는다. 값은 출력하지 않는다.
외부로 나가는 것은 2)의 질문과 가상 문서 조각뿐이다.
"""
import csv
import json
import os
import pathlib
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import uuid

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = "http://localhost:18081"
DB_CONTAINER = "ctl-test-db"


def call(path, data=None, headers=None):
    request = urllib.request.Request(BASE + path, data=data, headers=headers or {})
    try:
        with urllib.request.urlopen(request, timeout=600) as response:
            return response.status, json.loads(response.read())
    except urllib.error.HTTPError as error:
        return error.code, json.loads(error.read() or b"null")


def backend(extra, workdir):
    env = {k: v for k, v in os.environ.items() if not k.startswith(("CLOUD_LLM_", "OCR_"))}
    env["CLOUD_LLM_FALLBACK_MODELS"] = ""  # 평가는 지정한 모델 하나만 잰다
    env.update(DB_URL="jdbc:postgresql://127.0.0.1:5434/ai_assistant", DB_USER="ci", DB_PASSWORD="ci-throwaway",
               SERVER_PORT="18081", UPLOAD_DIR=str(workdir / "uploads"), **extra)
    jar = next(p for p in (ROOT / "backend/build/libs").glob("*.jar") if not p.name.endswith("-plain.jar"))
    log = open(workdir / "backend.log", "ab")
    process = subprocess.Popen(["java", "-Xmx384m", "-jar", str(jar)], env=env, stdout=log, stderr=log, cwd=workdir)
    for _ in range(120):
        try:
            if call("/api/health")[0] == 200:
                return process
        except OSError:
            pass
        time.sleep(1)
    process.kill()
    sys.exit(f"백엔드가 켜지지 않았습니다. {workdir / 'backend.log'}")


def stop(process):
    process.terminate()
    process.wait(timeout=30)


def psql(sql):
    return subprocess.run(["docker", "exec", DB_CONTAINER, "psql", "-U", "ci", "-d", "ai_assistant", "-At", "-c", sql],
                          check=True, capture_output=True, text=True, encoding="utf-8").stdout.strip()


def cloud_keys():
    values = {}
    for line in (ROOT / ".env").read_text(encoding="utf-8-sig").splitlines():
        key, sep, value = line.strip().partition("=")
        if sep and key in ("CLOUD_LLM_API_KEY", "CLOUD_LLM_MODEL"):
            values[key] = value.strip().strip('"')
    return values


def upload(path):
    boundary = "----rag" + uuid.uuid4().hex
    body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{path.name}"\r\n'
            "Content-Type: application/octet-stream\r\n\r\n").encode() + path.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
    status, result = call("/api/uploads", body, {"Content-Type": "multipart/form-data; boundary=" + boundary})
    assert status == 202, (path.name, status)
    return result["documentId"]


def main():
    out = pathlib.Path(sys.argv[1]).resolve()
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="rag-eval-"))
    assert psql("SELECT to_regclass('documents')") == "", "빈 일회용 DB에서만 실행합니다."
    samples = sorted((ROOT / "sample-data/mail").glob("*.eml")) + sorted((ROOT / "sample-data/kakao").glob("*.txt"))

    process = backend({}, workdir)
    try:
        ids = {upload(path): path.stem.split("_")[0] for path in samples}
        # 민감 문서는 이 단계에서도 로컬 모델로 처리돼 몇 분 걸린다. 다 끝나기 전에 넘어가면 질문과 처리가 섞인다.
        for _ in range(900):
            if psql("SELECT count(*) FROM documents WHERE status IN ('UPLOADED','PROCESSING')") == "0":
                break
            time.sleep(1)
        else:
            sys.exit("15분 안에 문서 읽기가 끝나지 않았습니다.")
    finally:
        stop(process)
    psql("UPDATE documents SET status = 'READY', failure_reason = NULL WHERE raw_text IS NOT NULL")
    print("문서", psql("SELECT count(*) FROM documents WHERE status = 'READY'"), "/", len(samples))

    with open(ROOT / "sample-data/labels/questions.csv", encoding="utf-8-sig", newline="") as f:
        questions = list(csv.DictReader(f))
    results = []
    process = backend(cloud_keys(), workdir)
    try:
        for question in questions:
            start = time.time()
            status, body = call("/api/memory/ask", json.dumps({"question": question["question"]}).encode(),
                                {"Content-Type": "application/json"})
            cited = sorted({ids[c["documentId"]] for c in body.get("citations", [])})
            results.append({"id": question["question_id"], "question": question["question"], "status": status,
                            "found": body.get("found"), "answer": body.get("answer"), "cited": cited,
                            "expected_answer": question["answer"], "expected_docs": question["source_doc_ids"],
                            "snippets": [c["snippet"] for c in body.get("citations", [])],
                            "error": body.get("message"), "seconds": round(time.time() - start, 1)})
            out.write_text(json.dumps(results, ensure_ascii=False, indent=1), encoding="utf-8")
            r = results[-1]
            print(r["id"], status, r["found"], cited, "정답문서", r["expected_docs"], f"{r['seconds']}초",
                  "|", r["answer"] or r["error"] or "")
    finally:
        stop(process)
    print("조각", psql("SELECT count(*) FROM chunks"), "| 로그", workdir / "backend.log")


if __name__ == "__main__":
    main()
