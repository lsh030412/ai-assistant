"""
PaddleOCR(Korean) 기반 로컬 영수증·문서 텍스트 추출 엔진.
OpenCV 전처리 + 가로 타일링 결과를 백엔드 LineAssembler가 바로 쓸 수 있는
바운딩 박스(vertices) 형식으로 반환한다.
"""

from threading import Lock
from typing import Any, Dict, List
import numpy as np
from paddleocr import PaddleOCR

from app.preprocessor import decode_image, enhance_for_ocr, split_into_horizontal_tiles


class LocalVisionOcrEngine:
    def __init__(self) -> None:
        self._lock = Lock()
        self._ocr = PaddleOCR(
            use_angle_cls=True,
            lang="korean",
            use_gpu=False,
            show_log=False,
        )

    def read_fields(self, raw_image: bytes | str) -> List[Dict[str, Any]]:
        image = decode_image(raw_image)
        if image is None:
            raise ValueError("이미지를 디코딩할 수 없습니다.")

        tiles = split_into_horizontal_tiles(image)
        fields: List[Dict[str, Any]] = []
        seen_keys: set[tuple[str, int]] = set()

        with self._lock:
            for y_offset, tile in tiles:
                enhanced = enhance_for_ocr(tile)
                result = self._ocr.ocr(enhanced, cls=True)
                if not result or not result[0]:
                    continue
                for line in result[0]:
                    box, (text, score) = line[0], line[1]
                    cleaned = str(text).strip()
                    if not cleaned or float(score) < 0.35:
                        continue
                    vertices = [
                        {"x": round(float(pt[0]), 1), "y": round(float(pt[1]) + y_offset, 1)}
                        for pt in box
                    ]
                    dedup_key = (cleaned, int(round((vertices[0]["y"]) / 12.0)))
                    if dedup_key in seen_keys:
                        continue
                    seen_keys.add(dedup_key)
                    fields.append(
                        {
                            "text": cleaned,
                            "score": round(float(score), 4),
                            "vertices": vertices,
                        }
                    )
        return fields
