"""켜 둔 로컬 백엔드(18080)에 가상 영수증 10장을 올려 필드별 정확도를 잰다. .env 는 읽지 않는다.

실행:  python -X utf8 scripts/ocr_eval.py
백엔드가 CLOVA(유료)와 Groq를 호출한다. 같은 이미지는 저장한 OCR 결과를 다시 쓴다.
"""
import csv
import json
import pathlib
import time
import urllib.request
import uuid

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = "http://localhost:18080"


def call(path, data=None, headers=None):
    request = urllib.request.Request(BASE + path, data=data, headers=headers or {})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.loads(response.read())


def upload(path):
    boundary = "----eval" + uuid.uuid4().hex
    head = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{path.name}"\r\n'
            "Content-Type: application/octet-stream\r\n\r\n").encode()
    body = head + path.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
    return call("/api/uploads", body, {"Content-Type": "multipart/form-data; boundary=" + boundary})["documentId"]


def wait(document_id):
    start = time.time()
    while True:
        document = call(f"/api/documents/{document_id}")
        if document["status"] in ("READY", "FAILED") or time.time() - start > 300:
            return document
        time.sleep(2)


def main():
    with open(ROOT / "sample-data/labels/receipts.csv", encoding="utf-8-sig", newline="") as f:
        labels = list(csv.DictReader(f))
    score = {"상호": 0, "날짜": 0, "합계": 0, "품목": 0, "합계 불일치 경고": 0}
    for label in labels:
        rid = label["receipt_id"]
        document = wait(upload(ROOT / "sample-data" / label["file"]))
        if document["status"] != "READY" or "receiptId" not in document:
            print(rid, "실패:", document["status"], document.get("failureReason", "영수증으로 판별하지 않음"))
            continue
        receipt = call(f"/api/receipts/{document['receiptId']}")
        want_items = [tuple(i.split("|")) for i in label["items"].split(";")]
        got_items = [(i.get("quantity"), i.get("price")) for i in receipt.get("items", [])]
        mismatch_warned = any("다릅니다" in w["reason"] for w in receipt.get("warnings", []))
        result = {
            "상호": receipt.get("vendor") == label["vendor"],
            "날짜": receipt.get("date") == label["date"],
            "합계": receipt.get("total") == int(label["total"]),
            # 품목은 개수·수량·단가가 모두 맞으면 일치 (이름은 띄어쓰기 차이가 있어 비교하지 않는다)
            "품목": got_items == [(int(q), int(p)) for _, q, p in want_items],
            "합계 불일치 경고": mismatch_warned == (label["total_matches_items"] == "false"),
        }
        for key, ok in result.items():
            score[key] += ok
        wrong = [k for k, ok in result.items() if not ok]
        print(rid, "모두 일치" if not wrong else "다름: " + ", ".join(
            f"{k}" for k in wrong) + f"  (읽은 값 {receipt.get('vendor')} {receipt.get('date')} {receipt.get('total')})")
    print()
    for key, value in score.items():
        print(f"{key}: {value}/{len(labels)}")


if __name__ == "__main__":
    main()
