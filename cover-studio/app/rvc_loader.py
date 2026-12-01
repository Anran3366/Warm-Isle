"""RVC v2 (40k, RMVPE) inference stack.

Loads:
  * ContentVec/HuBERT (fairseq checkpoint -> Transformers HubertModel, converted once)
  * RMVPE pitch extractor (vendored code)
  * SynthesizerTrnMs768NSFsid generator (.pth)
  * optional faiss retrieval index (.index)

Only CPU inference is supported here; everything runs float32.
"""

from __future__ import annotations

import gc
import json
import logging
import os
from pathlib import Path
from typing import Optional

import numpy as np
import torch
from torch import nn
from torch.nn import functional as F

logger = logging.getLogger("cover.rvc")

SAMPLE_RATE = 16000
WINDOW = 160  # 10 ms hop -> 100 fps
T_PAD = SAMPLE_RATE * 3  # RVC x_pad = 3s


class HubertModelWithFinalProj(nn.Module):
    """Mirror of RVC's wrapper: a HubertModel plus the 768->256 final projection."""

    def __init__(self, config):
        super().__init__()
        from transformers import HubertModel

        self.hubert = HubertModel(config)
        self.final_proj = nn.Linear(config.hidden_size, config.classifier_proj_size)

    def forward(self, input_values, attention_mask=None, output_hidden_states=False):
        out = self.hubert(
            input_values=input_values,
            attention_mask=attention_mask,
            output_hidden_states=output_hidden_states,
            return_dict=True,
        )
        return out


def _unwrap_state_dict(ckpt):
    if isinstance(ckpt, dict) and isinstance(ckpt.get("model"), dict):
        return ckpt["model"], ckpt
    return ckpt, ckpt if isinstance(ckpt, dict) else {}


def _find_prefix(state):
    marker = "feature_extractor.conv_layers.0.0.weight"
    for k in state:
        if k.endswith(marker):
            return k[: -len(marker)]
    raise KeyError("checkpoint does not look like a wav2vec/HuBERT encoder")


def _map_key(rel: str) -> Optional[str]:
    import re

    m = re.match(r"feature_extractor\.conv_layers\.(\d+)\.(\d+)\.(weight|bias)$", rel)
    if m:
        i, sub, kind = m.group(1), m.group(2), m.group(3)
        if sub == "0":
            return f"feature_extractor.conv_layers.{i}.conv.{kind}"
        if sub == "2":
            return f"feature_extractor.conv_layers.{i}.layer_norm.{kind}"
        return None
    if rel.startswith("post_extract_proj."):
        return "feature_projection.projection." + rel.split(".", 1)[1]
    if rel == "encoder.pos_conv.0.weight_g":
        return "encoder.pos_conv_embed.conv.parametrizations.weight.original0"
    if rel == "encoder.pos_conv.0.weight_v":
        return "encoder.pos_conv_embed.conv.parametrizations.weight.original1"
    if rel == "encoder.pos_conv.0.bias":
        return "encoder.pos_conv_embed.conv.bias"
    if rel.startswith("encoder.pos_conv_embed.conv."):
        return rel
    m = re.match(r"encoder\.layers\.(\d+)\.self_attn\.(k_proj|v_proj|q_proj|out_proj)\.(weight|bias)$", rel)
    if m:
        return f"encoder.layers.{m.group(1)}.attention.{m.group(2)}.{m.group(3)}"
    m = re.match(r"encoder\.layers\.(\d+)\.self_attn_layer_norm\.(weight|bias)$", rel)
    if m:
        return f"encoder.layers.{m.group(1)}.layer_norm.{m.group(2)}"
    m = re.match(r"encoder\.layers\.(\d+)\.fc1\.(weight|bias)$", rel)
    if m:
        return f"encoder.layers.{m.group(1)}.feed_forward.intermediate_dense.{m.group(2)}"
    m = re.match(r"encoder\.layers\.(\d+)\.fc2\.(weight|bias)$", rel)
    if m:
        return f"encoder.layers.{m.group(1)}.feed_forward.output_dense.{m.group(2)}"
    if rel.startswith("encoder.layers.") and ".final_layer_norm." in rel:
        return rel
    if rel.startswith("encoder.layer_norm."):
        return rel
    if rel.startswith("final_proj."):
        return "final_proj." + rel.split(".", 1)[1]
    return None


def _install_fairseq_stub() -> None:
    """The official hubert_base.pt pickles fairseq Dictionary objects.

    We only need the tensors, so register inert stubs instead of installing fairseq
    (which does not build on Python 3.11). The checkpoint is a trusted local model file.
    """
    import sys
    import types

    if "fairseq.data.dictionary" in sys.modules:
        return

    class _Stub:
        def __init__(self, *args, **kwargs):
            pass

        def __setstate__(self, state):
            if isinstance(state, dict):
                self.__dict__.update(state)

    for name in ("fairseq", "fairseq.data", "fairseq.data.dictionary"):
        mod = types.ModuleType(name)
        sys.modules[name] = mod
    sys.modules["fairseq.data.dictionary"].Dictionary = _Stub


def convert_hubert(src: str | Path, dst: str | Path) -> Path:
    """Convert the fairseq ContentVec/HuBERT checkpoint into a Transformers dir."""
    from transformers import HubertConfig

    dst = Path(dst)
    _install_fairseq_stub()
    ckpt = torch.load(str(src), map_location="cpu", weights_only=False)
    state, root = _unwrap_state_dict(ckpt)
    prefix = _find_prefix(state)
    cfg = root.get("cfg") or {}
    mcfg = cfg.get("model") or {}

    conv_bias = any(k.endswith("conv_layers.0.0.bias") for k in state)
    hidden = int(mcfg.get("encoder_embed_dim", 768))
    layers = int(mcfg.get("encoder_layers", 12))
    heads = int(mcfg.get("encoder_attention_heads", 12))
    ffn = int(mcfg.get("encoder_ffn_embed_dim", 3072))
    conv_pos = int(mcfg.get("conv_pos", 128))
    conv_pos_groups = int(mcfg.get("conv_pos_groups", 16))
    stable = bool(mcfg.get("layer_norm_first", False))

    config = HubertConfig(
        hidden_size=hidden,
        num_hidden_layers=layers,
        num_attention_heads=heads,
        intermediate_size=ffn,
        conv_dim=(512,) * 7,
        conv_stride=(5, 2, 2, 2, 2, 2, 2),
        conv_kernel=(10, 3, 3, 3, 3, 2, 2),
        conv_bias=conv_bias,
        conv_pos=conv_pos,
        conv_pos_groups=conv_pos_groups,
        hidden_act="gelu",
        feat_extract_activation="gelu",
        layer_norm_eps=1e-5,
        classifier_proj_size=256,
        do_stable_layer_norm=stable,
        final_dropout=0.0,
        hidden_dropout=0.0,
        activation_dropout=0.0,
        attention_dropout=0.0,
        feat_proj_dropout=0.0,
        feat_extract_dropout=0.0,
    )

    from transformers import HubertModel
    model = HubertModel(config)
    target = model.state_dict()
    mapped, skipped = {}, []
    for k, v in state.items():
        rel = k[len(prefix):]
        nk = _map_key(rel)
        if nk is None or nk not in target:
            skipped.append(rel)
            continue
        if tuple(v.shape) != tuple(target[nk].shape):
            logger.warning("shape mismatch %s -> %s: %s vs %s", rel, nk, v.shape, target[nk].shape)
            skipped.append(rel)
            continue
        mapped[nk] = v

    missing = [k for k in target if k not in mapped]
    # final_proj is absent in ContentVec checkpoints (trained with untied head); random is fine for v2.
    ignored = ("final_proj.", "feature_projection.layer_norm.", "masked_spec_embed")
    critical_missing = [k for k in missing if not k.startswith(ignored)]
    if critical_missing:
        raise RuntimeError(f"HuBERT conversion missing {len(critical_missing)} weights: {critical_missing[:5]}")
    model.load_state_dict(mapped, strict=False)
    model.eval()

    dst.mkdir(parents=True, exist_ok=True)
    model.save_pretrained(str(dst), safe_serialization=True)
    proj = nn.Linear(config.hidden_size, config.classifier_proj_size)
    proj_state = {k.split(".", 1)[1]: v for k, v in mapped.items() if k.startswith("final_proj.")}
    if proj_state:
        proj.load_state_dict(proj_state)
        torch.save({"final_proj": proj.state_dict()}, str(dst / "final_proj.pt"))
    (dst / "conversion.json").write_text(
        json.dumps({"source": str(src), "prefix": prefix, "skipped": skipped[:50]}, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    logger.info("HuBERT converted -> %s (%d tensors, %d skipped)", dst, len(mapped), len(skipped))
    return dst


class HubertEncoder:
    def __init__(self, model_dir: str | Path, device: str = "cpu"):
        from transformers import HubertModel

        model_dir = Path(model_dir)
        self.model = HubertModel.from_pretrained(str(model_dir), local_files_only=True)
        proj_path = model_dir / "final_proj.pt"
        self.final_proj = None
        if proj_path.exists():
            from transformers import HubertConfig

            cfg = HubertConfig.from_pretrained(str(model_dir))
            self.final_proj = nn.Linear(cfg.hidden_size, cfg.classifier_proj_size)
            self.final_proj.load_state_dict(torch.load(str(proj_path), map_location="cpu"))
            self.final_proj.eval()
        self.model.to(device).eval()
        self.device = device

    @torch.no_grad()
    def encode(self, wav16k: np.ndarray, version: str = "v2") -> torch.Tensor:
        x = torch.from_numpy(np.ascontiguousarray(wav16k, dtype=np.float32)).view(1, -1).to(self.device)
        if version == "v1":
            out = self.model(input_values=x, output_hidden_states=True, return_dict=True)
            feats = self.final_proj(out.hidden_states[9])
        else:
            feats = self.model(input_values=x, return_dict=True).last_hidden_state
        return feats  # [1, T, 768]


class RMVPEF0:
    def __init__(self, model_path: str | Path, device: str = "cpu"):
        from rvc.rmvpe import RMVPE

        self.model = RMVPE(str(model_path), is_half=False, device=device)

    def f0(self, wav16k: np.ndarray, thred: float = 0.03) -> np.ndarray:
        return self.model.infer_from_audio(wav16k, thred=thred)


class RvcSynthesizer:
    def __init__(self, pth_path: str | Path, index_path: str | Path | None, device: str = "cpu"):
        from rvc.models import (
            SynthesizerTrnMs256NSFsid,
            SynthesizerTrnMs256NSFsid_nono,
            SynthesizerTrnMs768NSFsid,
            SynthesizerTrnMs768NSFsid_nono,
        )

        cpt = torch.load(str(pth_path), map_location="cpu", weights_only=False)
        config = list(cpt["config"])
        cfg = cpt.get("config", [])
        self.version = cpt.get("version", "v1")
        self.if_f0 = int(cpt.get("f0", 1))
        self.tgt_sr = int(config[-1])
        n_spk = int(cpt["weight"]["emb_g.weight"].shape[0]) if "weight" in cpt else int(config[-3])
        config[-3] = n_spk
        self.n_spk = n_spk

        if self.version == "v2":
            cls = SynthesizerTrnMs768NSFsid if self.if_f0 == 1 else SynthesizerTrnMs768NSFsid_nono
        else:
            cls = SynthesizerTrnMs256NSFsid if self.if_f0 == 1 else SynthesizerTrnMs256NSFsid_nono

        net = cls(*config, is_half=False)
        state = cpt["weight"] if "weight" in cpt else cpt["model"]
        missing, unexpected = net.load_state_dict(state, strict=False)
        if missing:
            logger.warning("synthesizer missing keys: %s", missing[:5])
        if unexpected:
            logger.warning("synthesizer unexpected keys: %s", unexpected[:5])
        self.net = net.to(device).eval()
        self.device = device
        self.index = None
        self.index_vectors = None
        if index_path and Path(index_path).exists():
            import faiss

            index = faiss.read_index(str(index_path))
            try:
                index.nprobe = 1
            except Exception:
                pass
            self.index = index
            self.index_vectors = index.reconstruct_n(0, index.ntotal)
            logger.info("faiss index loaded: ntotal=%d dim=%d", index.ntotal, index.d)

    @torch.no_grad()
    def infer(self, feats: torch.Tensor, pitch: np.ndarray, pitchf: np.ndarray,
              index_rate: float = 0.75, protect: float = 0.33,
              seed: int = 1234) -> np.ndarray:
        torch.manual_seed(seed)
        np.random.seed(seed)
        feats = feats.float()
        feats0 = feats.clone() if protect < 0.5 else None

        if self.index is not None and index_rate != 0:
            npy = feats[0].cpu().numpy().astype("float32")
            score, ix = self.index.search(npy, k=8)
            score = np.maximum(score, 1e-6)
            weight = np.square(1.0 / score)
            weight /= weight.sum(axis=1, keepdims=True)
            npy = np.sum(self.index_vectors[ix] * np.expand_dims(weight, axis=2), axis=1)
            feats = torch.from_numpy(npy).unsqueeze(0) * index_rate + (1 - index_rate) * feats

        feats = F.interpolate(feats.permute(0, 2, 1), scale_factor=2).permute(0, 2, 1)
        if feats0 is not None:
            feats0 = F.interpolate(feats0.permute(0, 2, 1), scale_factor=2).permute(0, 2, 1)

        p_len = min(len(pitch), feats.shape[1])
        pitch = pitch[:p_len]
        pitchf = pitchf[:p_len]
        feats = feats[:, :p_len, :]

        pitch_t = torch.from_numpy(pitch.astype(np.int64)).unsqueeze(0)
        pitchf_t = torch.from_numpy(pitchf.astype(np.float32)).unsqueeze(0)

        if feats0 is not None:
            pitchff = pitchf_t.clone()
            pitchff[pitchf_t > 0] = 1
            pitchff[pitchf_t < 1] = protect
            pitchff = pitchff.unsqueeze(-1)[:, :p_len]
            feats = feats * pitchff + feats0[:, :p_len, :] * (1 - pitchff)

        sid = torch.tensor([0], dtype=torch.long)
        out = self.net.infer(feats, torch.tensor([p_len], dtype=torch.long), pitch_t, pitchf_t, sid)[0]
        return out[0, 0].float().cpu().numpy()

    def release(self):
        self.net = None
        self.index = None
        self.index_vectors = None
        gc.collect()


def change_rms(data1: np.ndarray, sr1: int, data2: np.ndarray, sr2: int, rate: float) -> np.ndarray:
    """Blend the output volume envelope toward the source (RVC rms_mix_rate)."""
    import librosa

    rms1 = librosa.feature.rms(y=data1, frame_length=sr1 // 2 * 2, hop_length=sr1 // 2)
    rms2 = librosa.feature.rms(y=data2, frame_length=sr2 // 2 * 2, hop_length=sr2 // 2)
    rms1 = torch.from_numpy(rms1).float()
    rms2 = torch.from_numpy(rms2).float()
    rms1 = F.interpolate(rms1.unsqueeze(0), size=data2.shape[0], mode="linear").squeeze()
    rms2 = F.interpolate(rms2.unsqueeze(0), size=data2.shape[0], mode="linear").squeeze()
    rms2 = torch.max(rms2, torch.zeros_like(rms2) + 1e-6)
    data2 = data2 * (torch.pow(rms1, 1 - rate) * torch.pow(rms2, rate - 1)).numpy()
    return data2.astype(np.float32)


def f0_to_coarse(f0: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """Match RVC's get_f0 conversion: interpolate unvoiced, coarse-mel bins 1..255."""
    f0 = f0.astype(np.float64).copy()
    uv = f0 == 0
    if uv.all():
        f0[:] = 100.0
    elif uv.any():
        idx = np.arange(len(f0))
        f0[uv] = np.interp(idx[uv], idx[~uv], f0[~uv])
    f0_mel_min = 1127 * np.log(1 + 50 / 700)
    f0_mel_max = 1127 * np.log(1 + 1100 / 700)
    f0_mel = 1127 * np.log(1 + f0 / 700)
    f0_mel[f0_mel > 0] = (f0_mel[f0_mel > 0] - f0_mel_min) * 254 / (f0_mel_max - f0_mel_min) + 1
    f0_mel[f0_mel <= 1] = 1
    f0_mel[f0_mel > 255] = 255
    return np.rint(f0_mel).astype(np.int32), f0.astype(np.float32)


class RvcEngine:
    def __init__(self, models_dir: str | Path, device: str = "cpu"):
        try:
            torch.set_num_threads(int(os.getenv("RVC_THREADS", "2")))
            torch.set_num_interop_threads(1)
        except Exception:
            pass
        models_dir = Path(models_dir)
        self.models_dir = models_dir
        self.device = device
        self.pth = next(models_dir.glob("*.pth"))
        self.index = next(iter(models_dir.glob("*.index")), None)
        hubert_dir = models_dir / "hubert_hf"
        if not (hubert_dir / "config.json").exists():
            logger.info("converting HuBERT checkpoint (one-off)...")
            convert_hubert(models_dir / "hubert_base.pt", hubert_dir)
        self.hubert = HubertEncoder(hubert_dir, device)
        self.rmvpe = RMVPEF0(models_dir / "rmvpe.pt", device)
        self.synth = RvcSynthesizer(self.pth, self.index, device)
        logger.info("RVC ready: %s sr=%d version=%s f0=%d index=%s",
                    self.pth.name, self.synth.tgt_sr, self.synth.version,
                    self.synth.if_f0, bool(self.synth.index))

    def convert(self, wav16k: np.ndarray, pitch_shift: int = 12,
                index_rate: float = 0.6, protect: float = 0.22,
                rms_mix_rate: float = 0.25) -> tuple[np.ndarray, int]:
        import scipy.signal as signal

        audio = np.asarray(wav16k, dtype=np.float32)
        peak = np.abs(audio).max() / 0.95
        if peak > 1:
            audio = audio / peak

        bh, ah = signal.butter(N=5, Wn=48, btype="high", fs=SAMPLE_RATE)
        audio = signal.filtfilt(bh, ah, audio).astype(np.float32)

        audio_pad = np.pad(audio, (T_PAD, T_PAD), mode="reflect")
        p_len = audio_pad.shape[0] // WINDOW

        f0 = self.rmvpe.f0(audio_pad, thred=0.03)
        f0 = f0 * pow(2, pitch_shift / 12)
        pitch, pitchf = f0_to_coarse(f0)
        if len(pitch) < p_len:
            pad = p_len - len(pitch)
            pitch = np.pad(pitch, (0, pad), mode="edge")
            pitchf = np.pad(pitchf, (0, pad), mode="edge")
        pitch, pitchf = pitch[:p_len], pitchf[:p_len]

        feats = self.hubert.encode(audio_pad, self.synth.version)
        audio_opt = self.synth.infer(feats, pitch, pitchf, index_rate=index_rate, protect=protect)
        audio_opt = audio_opt[T_PAD * self.synth.tgt_sr // SAMPLE_RATE:
                              -(T_PAD * self.synth.tgt_sr // SAMPLE_RATE)]
        if rms_mix_rate != 1:
            audio_opt = change_rms(wav16k, SAMPLE_RATE, audio_opt, self.synth.tgt_sr, rms_mix_rate)
        return audio_opt.astype(np.float32), self.synth.tgt_sr
