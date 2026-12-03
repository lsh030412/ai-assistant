"""CLOVA OCR 설정 확인: 가상 영수증 한 장을 보내 읽힌 글자를 보여 준다. 유료 호출 1건이 나간다.

실행 (저장소 폴더에서):  python -X utf8 scripts/ocr_check.py        # r01
                         python -X utf8 scripts/ocr_check.py r10    # 다른 번호

.env 에서 OCR_API_KEY, OCR_INVOKE_URL 만 읽는다. 키와 주소는 출력하지 않는다.
"""
import base64
import json
import pathlib
import re
import sys
import time
import urllib.error
import urllib.request
import uuid

ROOT = pathlib.Path(__file__).resolve().parent.parent
NAMES = ("OCR_API_KEY", "OCR_INVOKE_URL")


def settings():
    values = {}
    env = ROOT / ".env"
    if not env.exists():
        sys.exit(".env 파일이 없습니다: " + str(env))
    for line in env.read_text(encoding="utf-8-sig").splitlines():
        key, sep, value = line.strip().partition("=")
        if sep and key.strip() in NAMES:
            values[key.strip()] = value.strip().strip('"').strip("'")
    missing = [n for n in NAMES if not values.get(n)]
    if missing:
        sys.exit(".env 에 값이 비어 있습니다: " + ", ".join(missing))
    if not values["OCR_INVOKE_URL"].startswith("https://"):
        sys.exit("OCR_INVOKE_URL 이 https:// 로 시작하지 않습니다. API Gateway의 Invoke URL을 넣으세요.")
    return values


def main():
    rid = sys.argv[1] if len(sys.argv) > 1 else "r01"
    # 가상 영수증만 보낸다. 다른 파일은 받지 않는다.
    if not re.fullmatch(r"r(0[1-9]|10)", rid):
        sys.exit("r01 ~ r10 중 하나를 적으세요.")
    image = ROOT / "sample-data" / "receipts" / f"{rid}.png"
    values = settings()
    body = {
        "version": "V2",
        "requestId": str(uuid.uuid4()),
        "timestamp": int(time.time() * 1000),
        "lang": "ko",
        "images": [{"format": "png", "name": rid, "data": base64.b64encode(image.read_bytes()).decode()}],
    }
    request = urllib.request.Request(
        values["OCR_INVOKE_URL"],
        data=json.dumps(body).encode(),
        headers={"Content-Type": "application/json", "X-OCR-SECRET": values["OCR_API_KEY"]},
    )
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            result = json.loads(response.read())
    except urllib.error.HTTPError as error:
        try:
            detail = json.loads(error.read())
            info = detail.get("error", detail)
            reason = f"{info.get('errorCode', info.get('code', ''))} {info.get('message', '')}"
        except (ValueError, AttributeError):
            reason = ""
        sys.exit(f"실패: HTTP {error.code} {reason}".replace(values["OCR_API_KEY"], "***"))
    except urllib.error.URLError as error:
        sys.exit(f"실패: 주소에 연결하지 못했습니다 ({type(error.reason).__name__}). OCR_INVOKE_URL을 확인하세요.")

    first = (result.get("images") or [{}])[0]
    print(f"[{rid}] 결과: {first.get('inferResult')} {first.get('message', '')}")
    line = []
    for field in first.get("fields", []):
        line.append(field.get("inferText", ""))
        if field.get("lineBreak"):
            print("  " + " ".join(line))
            line = []
    if line:
        print("  " + " ".join(line))


if __name__ == "__main__":
    main()
