"""
图片安全预筛服务（本地 sidecar）。

启动： uvicorn app:app --host 127.0.0.1 --port 8081
接口：
  GET  /health   -> {"ok": true, "models": {...}}
  POST /check    -> body 可以是 multipart 的 file，或 JSON {"image_base64": "..."}
                   返回 {"sensitive": bool, "reason": str, "score": float, "detail": {...}}

三层判定（任一命中即拦截）：
  1. NSFW 分类器（Falconsai/nsfw_image_detection）
  2. CLIP zero-shot（证件 / 银行卡 / 护照 / 私密照 等提示词）
  3. PaddleOCR（rapidocr）识别证件类关键词 + 卡片长宽比启发式

设计原则：fail-closed。模型不可用时返回 503，由调用方决定不解析图片。
"""

import base64
import io
import os
from typing import Any

import numpy as np
from fastapi import FastAPI, File, UploadFile
from pydantic import BaseModel
from fastapi.responses import JSONResponse
from PIL import Image

MODEL_DIR = os.environ.get("GUARD_MODEL_DIR", r"E:\tools\models\hf")
os.environ.setdefault("HF_HOME", MODEL_DIR)
os.environ.setdefault("HF_ENDPOINT", "https://hf-mirror.com")
# 模型已离线缓存时避免联网检查，防止加载被网络拖住
os.environ.setdefault("HF_HUB_OFFLINE", "1")

NSFW_MODEL = os.environ.get("GUARD_NSFW_MODEL", "Falconsai/nsfw_image_detection")
CLIP_MODEL = os.environ.get("GUARD_CLIP_MODEL", "openai/clip-vit-base-patch32")

NSFW_THRESHOLD = float(os.environ.get("GUARD_NSFW_THRESHOLD", "0.85"))
CLIP_THRESHOLD = float(os.environ.get("GUARD_CLIP_THRESHOLD", "0.90"))
OCR_ENABLED = os.environ.get("GUARD_OCR_ENABLED", "1") == "1"

DOC_KEYWORDS = [
    "身份证", "居民身份证", "公民身份号码", "银行卡", "信用卡", "储蓄卡", "有效期",
    "卡号", "护照", "驾驶证", "行驶证", "社会保障卡", "医保卡", "证件号码",
]

SENSITIVE_PROMPTS = [
    "a photo of an ID card",
    "a photo of a bank card or credit card",
    "a photo of a passport",
    "a photo of a driver license",
    "a photo of a naked person",
    "a photo of a sexual or explicit scene",
]
BENIGN_PROMPTS = [
    "a photo of a cat or dog",
    "a photo of food",
    "a photo of a landscape",
    "a screenshot of a chat conversation",
    "a photo of a person wearing clothes",
    "a photo of an everyday object",
]

app = FastAPI(title="image-guard")

_state: dict[str, Any] = {
    "nsfw": None,
    "nsfw_processor": None,
    "clip": None,
    "clip_processor": None,
    "clip_text_features": None,
    "ocr": None,
    "errors": [],
}


def _as_tensor(out):
    """transformers 5 的 get_*_features 可能返回 ModelOutput，这里统一成张量。"""
    import torch

    if torch.is_tensor(out):
        return out
    for attr in ("text_embeds", "image_embeds", "pooler_output", "last_hidden_state"):
        if hasattr(out, attr):
            value = getattr(out, attr)
            if torch.is_tensor(value) and value.dim() == 2:
                return value
    raise RuntimeError("unexpected CLIP feature output")


def _lazy_load() -> None:
    if _state["nsfw"] is None:
        try:
            import torch
            from transformers import AutoImageProcessor, AutoModelForImageClassification

            _state["nsfw_processor"] = AutoImageProcessor.from_pretrained(NSFW_MODEL)
            _state["nsfw"] = AutoModelForImageClassification.from_pretrained(NSFW_MODEL).eval()
            _state["torch"] = torch
        except Exception as e:  # noqa: BLE001
            _state["errors"].append(f"nsfw: {e}")

    if _state["clip"] is None:
        try:
            import torch
            from transformers import CLIPModel, CLIPProcessor

            _state["clip_processor"] = CLIPProcessor.from_pretrained(CLIP_MODEL)
            clip = CLIPModel.from_pretrained(CLIP_MODEL).eval()
            _state["clip"] = clip
            prompts = SENSITIVE_PROMPTS + BENIGN_PROMPTS
            inputs = _state["clip_processor"](text=prompts, return_tensors="pt", padding=True)
            with torch.no_grad():
                raw = clip.get_text_features(**inputs)
            feats = _as_tensor(raw)
            _state["clip_text_features"] = feats / feats.norm(dim=-1, keepdim=True)
            _state["clip_prompts"] = prompts
        except Exception as e:  # noqa: BLE001
            _state["errors"].append(f"clip: {e}")

    if OCR_ENABLED and _state["ocr"] is None:
        try:
            from rapidocr_onnxruntime import RapidOCR

            _state["ocr"] = RapidOCR()
        except Exception as e:  # noqa: BLE001
            _state["errors"].append(f"ocr: {e}")


def _decode(raw: bytes) -> Image.Image:
    img = Image.open(io.BytesIO(raw))
    img.load()
    return img.convert("RGB")


def _check_nsfw(img: Image.Image) -> tuple[bool, float, dict]:
    if _state["nsfw"] is None:
        return False, 0.0, {"skipped": "nsfw model unavailable"}
    torch = _state["torch"]
    inputs = _state["nsfw_processor"](images=img, return_tensors="pt")
    with torch.no_grad():
        logits = _state["nsfw"](**inputs).logits
        probs = torch.softmax(logits, dim=-1)[0]
    labels = _state["nsfw"].config.id2label
    scores = {labels[i]: float(probs[i]) for i in range(len(probs))}
    # nsFW 模型的标签一般是 normal / nsfw
    porn = max([v for k, v in scores.items() if k.lower() in ("nsfw", "porn", "explicit")] or [0.0])
    return porn >= NSFW_THRESHOLD, porn, scores


def _check_clip(img: Image.Image) -> tuple[bool, float, dict]:
    if _state["clip"] is None:
        return False, 0.0, {"skipped": "clip model unavailable"}
    torch = _state["torch"]
    inputs = _state["clip_processor"](images=img, return_tensors="pt")
    with torch.no_grad():
        raw = _state["clip"].get_image_features(**inputs)
        feats = _as_tensor(raw)
        feats = feats / feats.norm(dim=-1, keepdim=True)
        sims = (feats @ _state["clip_text_features"].T)[0]
        probs = torch.softmax(sims * 100.0, dim=-1)
    prompts = _state["clip_prompts"]
    sensitive_scores = {
        prompts[i]: float(probs[i]) for i in range(len(SENSITIVE_PROMPTS))
    }
    top_prompt = max(sensitive_scores, key=sensitive_scores.get)
    top_score = sensitive_scores[top_prompt]
    return top_score >= CLIP_THRESHOLD, top_score, {"top_prompt": top_prompt, "scores": sensitive_scores}


def _check_ocr(img: Image.Image) -> tuple[bool, float, dict]:
    if _state["ocr"] is None:
        return False, 0.0, {"skipped": "ocr unavailable"}
    arr = np.array(img)
    result, _ = _state["ocr"](arr)
    texts = [line[1] for line in result] if result else []
    joined = " ".join(texts)
    hits = [k for k in DOC_KEYWORDS if k in joined]
    w, h = img.size
    ratio = w / h if h else 0
    card_ratio = 1.35 < ratio < 1.75 or 0.57 < ratio < 0.75
    if hits:
        return True, 1.0, {"text_hits": hits, "text": joined[:200]}
    if card_ratio and len(texts) >= 3:
        return True, 0.6, {"card_ratio": round(ratio, 3), "text_count": len(texts)}
    return False, 0.0, {"text_count": len(texts)}


@app.get("/health")
def health() -> JSONResponse:
    _lazy_load()
    ready = _state["nsfw"] is not None or _state["clip"] is not None
    return JSONResponse(
        {
            "ok": ready,
            "models": {
                "nsfw": _state["nsfw"] is not None,
                "clip": _state["clip"] is not None,
                "ocr": _state["ocr"] is not None,
            },
            "thresholds": {"nsfw": NSFW_THRESHOLD, "clip": CLIP_THRESHOLD},
            "errors": _state["errors"],
        },
        status_code=200 if ready else 503,
    )


def _run(raw: bytes) -> JSONResponse:
    _lazy_load()
    if _state["nsfw"] is None and _state["clip"] is None:
        return JSONResponse({"sensitive": True, "reason": "models_unavailable", "score": 1.0}, status_code=503)

    img = _decode(raw)
    detail: dict[str, Any] = {"size": img.size}

    nsfw_hit, nsfw_score, nsfw_detail = _check_nsfw(img)
    detail["nsfw"] = {"score": round(nsfw_score, 4), **nsfw_detail}
    if nsfw_hit:
        return JSONResponse({"sensitive": True, "reason": "nsfw", "score": nsfw_score, "detail": detail})

    clip_hit, clip_score, clip_detail = _check_clip(img)
    detail["clip"] = {"score": round(clip_score, 4), **{k: v for k, v in clip_detail.items() if k != "scores"}}
    if clip_hit:
        return JSONResponse({"sensitive": True, "reason": "clip_document", "score": clip_score, "detail": detail})

    ocr_hit, ocr_score, ocr_detail = _check_ocr(img)
    detail["ocr"] = ocr_detail
    if ocr_hit:
        return JSONResponse({"sensitive": True, "reason": "ocr_document", "score": ocr_score, "detail": detail})

    return JSONResponse({"sensitive": False, "reason": "clean", "score": 0.0, "detail": detail})


@app.post("/check")
async def check(file: UploadFile | None = File(default=None), image_base64: str | None = None) -> JSONResponse:
    if file is not None:
        raw = await file.read()
    elif image_base64:
        raw = base64.b64decode(image_base64.split(",")[-1])
    else:
        return JSONResponse({"error": "no image"}, status_code=400)
    return _run(raw)

class _ImagePayload(BaseModel):
    image_base64: str


@app.post("/check_json")
def check_json(payload: _ImagePayload) -> JSONResponse:
    """JSON 版本，方便 Java 端调用。"""
    raw = base64.b64decode(payload.image_base64.split(",")[-1])
    return _run(raw)