"""
로컬 비전 OCR FastAPI 서버 (포트 18090).
daon217/swproject(kkulpick_vision)의 OpenCV + PaddleOCR 파이프라인을
AI Assistant 백엔드 OcrGateway 규격에 맞게 경량화한 서비스.
"""

from contextlib import asynccontextmanager
from typing import Any, Dict, List, Optional
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel

from app.ocr_engine import LocalVisionOcrEngine

engine: Optional[LocalVisionOcrEngine] = None


@asynccontextmanager
async def lifespan(_: FastAPI):
    global engine
    engine = LocalVisionOcrEngine()
    yield


app = FastAPI(title="AI Assistant Local Vision OCR", version="1.0.0", lifespan=lifespan)


class OcrRequest(BaseModel):
    data: str
    format: Optional[str] = "png"


class Vertex(BaseModel):
    x: float
    y: float


class OcrField(BaseModel):
    text: str
    score: float
    vertices: List[Vertex]


class OcrResponse(BaseModel):
    fields: List[OcrField]


@app.get("/health")
def health() -> Dict[str, Any]:
    return {"status": "UP", "engine": "paddleocr-korean", "ready": engine is not None}


@app.post("/ocr", response_model=OcrResponse)
def run_ocr(req: OcrRequest) -> OcrResponse:
    if engine is None:
        raise HTTPException(status_code=503, detail="OCR 엔진을 초기화하는 중입니다.")
    try:
        fields = engine.read_fields(req.data)
    except ValueError as ex:
        raise HTTPException(status_code=400, detail=str(ex)) from ex
    except Exception as ex:
        raise HTTPException(status_code=500, detail=f"OCR 처리 실패: {ex}") from ex
    return OcrResponse(fields=fields)
