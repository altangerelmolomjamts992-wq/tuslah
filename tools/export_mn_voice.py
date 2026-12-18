#!/usr/bin/env python3
"""Meta-ийн MMS монгол хоолойг (facebook/mms-tts-mon) утсан дээр ажиллах ONNX болгоно.

Гаралт (<out_dir> дотор):
  mn-voice.onnx        — дуу үүсгэх загвар (input_ids, attention_mask -> waveform)
  mn-voice.json        — үсгийн толь ба тохиргоо (Kotlin талын токенжуулагч ашиглана)

Загварын лиценз: CC-BY-NC 4.0 (арилжааны бус, хувийн хэрэглээнд).
"""
import json
import shutil
import sys
import tempfile
from pathlib import Path

from optimum.exporters.onnx import main_export
from transformers import AutoTokenizer, VitsConfig

MODEL = "facebook/mms-tts-mon"
out = Path(sys.argv[1] if len(sys.argv) > 1 else "voice")
out.mkdir(parents=True, exist_ok=True)

tok = AutoTokenizer.from_pretrained(MODEL)
cfg = VitsConfig.from_pretrained(MODEL)
assert not getattr(tok, "is_uroman", False), "Монгол загвар латинчлал шаардахгүй байх ёстой"
assert not getattr(tok, "phonemize", False)

vocab = tok.get_vocab()
meta = {
    "model": MODEL,
    "license": "CC-BY-NC-4.0",
    "sample_rate": cfg.sampling_rate,
    "add_blank": bool(tok.add_blank),
    "normalize": bool(tok.normalize),
    "vocab": vocab,
}
(out / "mn-voice.json").write_text(json.dumps(meta, ensure_ascii=False), encoding="utf-8")
print("vocab:", "".join(sorted(k for k in vocab if len(k) == 1)))
print("multi-char tokens:", [k for k in vocab if len(k) != 1])


def kotlin_like(text: str) -> list[int]:
    """Апп доторх (MongolVoice.kt) токенжуулагчтай яг ижил алгоритм."""
    s = "".join(c if c in vocab else c.lower() for c in text) if meta["normalize"] else text
    s = "".join(c for c in s if c in vocab).strip()
    ids = [vocab[c] for c in s]
    if meta["add_blank"]:
        res = [0] * (len(ids) * 2 + 1)
        res[1::2] = ids
        ids = res
    return ids


for t in ["Сайн байна уу? Одоо оройн таван цаг гучин минут болж байна.",
          "Мишээ рүү залгаж байна", "Өнөөдөр Баасан гараг, Ютүбээс дуу тавьж байна!"]:
    ref = tok(t)["input_ids"]
    mine = kotlin_like(t)
    assert ref == mine, f"Токенжуулалт зөрлөө: {t}\n{ref}\n{mine}"
print("tokenizer check OK")

with tempfile.TemporaryDirectory() as tmp:
    main_export(MODEL, output=tmp, task="text-to-audio", opset=17)
    shutil.copy(Path(tmp) / "model.onnx", out / "mn-voice.onnx")
print("exported:", (out / "mn-voice.onnx").stat().st_size // 1_000_000, "MB")
