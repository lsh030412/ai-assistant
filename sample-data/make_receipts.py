"""가상 영수증 이미지 10장과 정답 라벨을 만든다. 모든 상호·번호·카드 정보는 지어낸 것이다.

실행: python sample-data/make_receipts.py   (Pillow 필요, 윈도우 맑은 고딕 사용)
r07은 합계가 품목 합과 일부러 다르다(검증 규칙 시험용). r08~r10은 기울임·흐림·잡음을 넣었다.
"""
import csv
import pathlib
import random

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT / "receipts"
FONT = r"C:\Windows\Fonts\malgun.ttf"
BOLD = r"C:\Windows\Fonts\malgunbd.ttf"
WIDTH = 576

# (id, 상호, 날짜, 날짜 표기, 품목[(이름, 수량, 단가)], 합계(None이면 품목 합), 효과)
RECEIPTS = [
    ("r01", "다온포장", "2026-11-05", "2026-11-05 14:12", [("새틴 리본 25mm", 15, 5000)], None, ()),
    ("r02", "푸른인쇄", "2026-11-09", "2026/11/09 10:41", [("명함 인쇄 500매", 2, 18000), ("라벨 용지", 3, 7500)], None, ()),
    ("r03", "새벽문구", "2026-11-11", "2026.11.11 18:03", [("마스킹 테이프", 10, 1200), ("커터칼", 2, 2500), ("딱풀", 5, 800)], None, ()),
    ("r04", "햇살카페", "2026-11-13", "26-11-13 15:27", [("아메리카노", 2, 4500), ("레몬 타르트", 1, 6800)], None, ()),
    ("r05", "든든택배", "2026-11-17", "2026년 11월 17일 11:05", [("택배 운임(중)", 6, 4000)], None, ()),
    ("r06", "골목철물", "2026-11-19", "2026-11-19 09:58", [("글루건 심 1kg", 1, 11000), ("목공 장갑", 4, 1500)], None, ()),
    ("r07", "모아마트", "2026-11-23", "2026-11-23 19:44", [("생수 2L", 6, 1100), ("물티슈", 3, 1900)], 13300, ()),
    ("r08", "다온포장", "2026-11-25", "2026-11-25 13:30", [("크라프트지", 10, 13500)], None, ("tilt",)),
    ("r09", "바른주유소", "2026-11-27", "2026-11-27 08:15", [("휘발유 리터", 30, 1650)], None, ("blur", "faded")),
    ("r10", "푸른인쇄", "2026-11-30", "2026.11.30 16:52", [("포스터 A2", 20, 2300), ("코팅", 20, 400)], None, ("tilt", "noise")),
]


def font(size, bold=False):
    return ImageFont.truetype(BOLD if bold else FONT, size)


def draw_receipt(index, vendor, date_text, items, total, effects):
    rng = random.Random(index)
    height = 640 + 66 * len(items)
    img = Image.new("L", (WIDTH, height), 255)
    d = ImageDraw.Draw(img)
    ink = 90 if "faded" in effects else 20
    y = 30

    def line(text, size=24, bold=False, center=False, right=None, gap=12):
        nonlocal y
        f = font(size, bold)
        x = (WIDTH - d.textlength(text, font=f)) / 2 if center else 34
        d.text((x, y), text, font=f, fill=ink)
        if right is not None:
            d.text((WIDTH - 34 - d.textlength(right, font=f), y), right, font=f, fill=ink)
        y += size + gap

    def rule():
        nonlocal y
        d.line((30, y, WIDTH - 30, y), fill=ink, width=2)
        y += 18

    line(vendor, 40, True, center=True, gap=20)
    line(f"사업자번호 000-00-{index:05d}", 20, center=True)
    line("TEL 000-000-0000", 20, center=True, gap=18)
    line(f"거래일시 {date_text}", 22)
    rule()
    line("품목  (수량 x 단가)", 22, right="금액")
    rule()
    for name, qty, price in items:
        line(name, 24, gap=6)
        line(f"   {qty} x {price:,}", 22, right=f"{qty * price:,}")
    rule()
    supply = round(total / 1.1)
    line("공급가액", 22, right=f"{supply:,}")
    line("부가세", 22, right=f"{total - supply:,}")
    line("합계", 34, True, right=f"{total:,}원", gap=18)
    rule()
    line("카드 0000-****-****-0000", 20)
    line(f"승인번호 {index:08d}", 20, gap=26)
    line("* 가상 샘플 영수증 (실제 거래 아님) *", 18, center=True)
    img = img.crop((0, 0, WIDTH, y + 30))

    if "noise" in effects:
        px = img.load()
        for _ in range(img.width * img.height // 25):
            x, yy = rng.randrange(img.width), rng.randrange(img.height)
            px[x, yy] = rng.randrange(80, 230)
    if "blur" in effects:
        img = img.filter(ImageFilter.GaussianBlur(1.0))
    if "tilt" in effects:
        img = img.rotate(rng.choice((-4.0, 3.5)), expand=True, fillcolor=200, resample=Image.BICUBIC)
    return img


def main():
    OUT.mkdir(exist_ok=True)
    rows = []
    for index, (rid, vendor, date, date_text, items, override, effects) in enumerate(RECEIPTS, start=1):
        items_sum = sum(q * p for _, q, p in items)
        total = items_sum if override is None else override
        draw_receipt(index, vendor, date_text, items, total, effects).save(OUT / f"{rid}.png", optimize=True)
        rows.append({
            "receipt_id": rid,
            "file": f"receipts/{rid}.png",
            "vendor": vendor,
            "date": date,
            "total": total,
            "items": ";".join(f"{n}|{q}|{p}" for n, q, p in items),
            "total_matches_items": "true" if total == items_sum else "false",
            "effects": "+".join(effects),
        })
    with open(ROOT / "labels" / "receipts.csv", "w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
    print(f"영수증 {len(rows)}장, 라벨 labels/receipts.csv")


if __name__ == "__main__":
    main()
