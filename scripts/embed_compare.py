"""로컬 Ollama 임베딩 모델 비교. 가상 메일·카톡(sample-data)과 questions.csv로 검색 성능을 잰다.

실행:  python -X utf8 scripts/embed_compare.py
문서와 질문은 이 컴퓨터의 Ollama(localhost:11434)로만 보낸다.
"""
import csv
import email
import json
import math
import pathlib
import time
import urllib.request
from email import policy

ROOT = pathlib.Path(__file__).resolve().parent.parent / "sample-data"
OLLAMA = "http://localhost:11434"
SIZE, OVERLAP = 600, 100
QWEN_PREFIX = "Instruct: Given a question about business records, retrieve passages that answer it\nQuery: "
RUNS = [("bge-m3", ""), ("qwen3-embedding:0.6b", ""), ("qwen3-embedding:0.6b", QWEN_PREFIX)]


def documents():
    for path in sorted((ROOT / "mail").glob("*.eml")):
        message = email.message_from_bytes(path.read_bytes(), policy=policy.default)
        body = message.get_body(preferencelist=("plain", "html"))
        head = f"제목: {message['subject']}\n보낸 사람: {message['from']}\n날짜: {message['date']}\n"
        yield path.stem.split("_")[0], head + (body.get_content() if body else "")
    for path in sorted((ROOT / "kakao").glob("*.txt")):
        yield path.stem.split("_")[0], path.read_text(encoding="utf-8-sig")


def chunks(text):
    start = 0
    while start < len(text):
        yield text[start:start + SIZE]
        if start + SIZE >= len(text):
            break
        start += SIZE - OVERLAP


def post(path, payload):
    request = urllib.request.Request(OLLAMA + path, json.dumps(payload).encode(), {"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=600) as response:
        return json.loads(response.read())


def embed(model, texts):
    vectors = []
    for i in range(0, len(texts), 8):
        vectors += post("/api/embed", {"model": model, "input": texts[i:i + 8], "keep_alive": "2m"})["embeddings"]
    return [[x / math.sqrt(sum(y * y for y in v)) for x in v] for v in vectors]


def main():
    pieces = [(doc, piece) for doc, text in documents() for piece in chunks(text)]
    with open(ROOT / "labels/questions.csv", encoding="utf-8-sig", newline="") as f:
        questions = list(csv.DictReader(f))
    print(f"문서 {len({d for d, _ in pieces})}개, 조각 {len(pieces)}개, 질문 {len(questions)}개")
    for model, prefix in RUNS:
        start = time.time()
        index = embed(model, [p for _, p in pieces])
        index_seconds = time.time() - start
        loaded = [m for m in json.loads(urllib.request.urlopen(OLLAMA + "/api/ps", timeout=30).read())["models"]]
        start = time.time()
        queries = embed(model, [prefix + q["question"] for q in questions])
        query_seconds = (time.time() - start) / len(questions)
        hits = {1: 0, 3: 0, 5: 0}
        answerable_top, unanswerable_top, missed = [], [], []
        for question, vector in zip(questions, queries):
            scores = {}
            for (doc, _), other in zip(pieces, index):
                score = sum(a * b for a, b in zip(vector, other))
                scores[doc] = max(score, scores.get(doc, -1))
            ranked = sorted(scores, key=scores.get, reverse=True)
            top = scores[ranked[0]]
            if question["answerable"] != "true":
                unanswerable_top.append(top)
                continue
            answerable_top.append(top)
            wanted = set(question["source_doc_ids"].split(";"))
            for k in hits:
                hits[k] += wanted <= set(ranked[:k])
            if not wanted <= set(ranked[:5]):
                missed.append(f"{question['question_id']}(정답 {sorted(wanted)}, 상위 {ranked[:5]})")
        n = len(answerable_top)
        print(f"\n== {model}{' + 질의 지시문' if prefix else ''} (차원 {len(index[0])})")
        print(f"   정답 문서가 모두 상위 1/3/5 안: {hits[1]}/{n}, {hits[3]}/{n}, {hits[5]}/{n}")
        print(f"   최고 유사도: 답 있는 질문 {min(answerable_top):.3f}~{max(answerable_top):.3f}, "
              f"답 없는 질문 {min(unanswerable_top):.3f}~{max(unanswerable_top):.3f}")
        memory = ", ".join(f"{m['name']} {m['size'] / 1e9:.1f}GB" for m in loaded)
        print(f"   색인 {index_seconds:.1f}초, 질문당 {query_seconds:.2f}초, 올라간 모델 {memory}")
        if missed:
            print("   상위 5에 못 든 질문:", "; ".join(missed))
        post("/api/embed", {"model": model, "input": "x", "keep_alive": 0})


if __name__ == "__main__":
    main()
