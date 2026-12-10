"""
OpenCV 기반 영수증·문서 이미지 전처리 모듈.
daon217/swproject(kkulpick_vision)의 preprocessor.py를 경량화해 적용.
- Base64/Bytes 디코딩
- 세로가 긴 이미지의 가로 블록 타일링(Tiling)
- Grayscale + CLAHE 국소 대비 향상 + 가우시안 언샤프 마스크 선명화
"""

import base64
from typing import List, Optional, Tuple
import cv2
import numpy as np

TILE_MAX_HEIGHT = 1600
TILE_OVERLAP = 160
CLAHE_CLIP_LIMIT = 2.0
CLAHE_TILE_GRID_SIZE = (8, 8)


def decode_image(image_source: bytes | str) -> Optional[np.ndarray]:
    """Base64 문자열 또는 Raw Bytes를 OpenCV BGR 배열로 디코딩한다."""
    try:
        if isinstance(image_source, str):
            if "," in image_source:
                image_source = image_source.split(",", 1)[1]
            raw_bytes = base64.b64decode(image_source)
        elif isinstance(image_source, (bytes, bytearray)):
            raw_bytes = bytes(image_source)
        else:
            return None

        np_arr = np.frombuffer(raw_bytes, dtype=np.uint8)
        return cv2.imdecode(np_arr, cv2.IMREAD_COLOR)
    except Exception:
        return None


def split_into_horizontal_tiles(
    image: np.ndarray,
    tile_height: int = TILE_MAX_HEIGHT,
    overlap: int = TILE_OVERLAP,
) -> List[Tuple[int, np.ndarray]]:
    """세로로 긴 영수증·문서 이미지를 가로 타일로 분할한다."""
    height, _ = image.shape[:2]
    if height <= tile_height:
        return [(0, image)]

    tiles: List[Tuple[int, np.ndarray]] = []
    stride = max(tile_height - overlap, 200)
    for y_start in range(0, height, stride):
        y_end = min(y_start + tile_height, height)
        tiles.append((y_start, image[y_start:y_end, :]))
        if y_end >= height:
            break
    return tiles


def enhance_for_ocr(image: np.ndarray) -> np.ndarray:
    """CLAHE 국소 대비 보정과 언샤프 마스크로 흐릿한 영수증 글자를 선명화한다."""
    gray = cv2.cvtColor(image, cv2.COLOR_BGR2GRAY) if len(image.shape) == 3 else image.copy()
    clahe = cv2.createCLAHE(clipLimit=CLAHE_CLIP_LIMIT, tileGridSize=CLAHE_TILE_GRID_SIZE)
    clahe_img = clahe.apply(gray)
    blurred = cv2.GaussianBlur(clahe_img, (3, 3), 0)
    sharpened = cv2.addWeighted(clahe_img, 1.5, blurred, -0.5, 0)
    return cv2.cvtColor(sharpened, cv2.COLOR_GRAY2BGR)
