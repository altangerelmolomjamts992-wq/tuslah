#!/usr/bin/env python3
"""ONNX монгол хоолойг onnxruntime-оор ажиллуулж туршилтын WAV үүсгэнэ."""
import json
import sys
import time
import wave

import numpy as np
import onnxruntime as ort

d = sys.argv[1]
wav_out = sys.argv[2]
meta = json.load(open(f"{d}/mn-voice.json", encoding="utf-8"))
vocab = meta["vocab"]


def ids(text):
    for a, b in meta.get("char_map", {}).items():
        text = text.replace(a, b)
    s = "".join(c if c in vocab else c.lower() for c in text)
    s = "".join(c for c in s if c in vocab).strip()
    x = [vocab[c] for c in s]
    if meta["add_blank"]:
        r = [0] * (len(x) * 2 + 1)
        r[1::2] = x
        x = r
    return np.array([x], dtype=np.int64)


sess = ort.InferenceSession(f"{d}/mn-voice.onnx", providers=["CPUExecutionProvider"])
print("inputs:", [(i.name, i.type, i.shape) for i in sess.get_inputs()])
print("outputs:", [(o.name, o.shape) for o in sess.get_outputs()])

text = "Сайн байна уу! Өглөөний мэнд, өдөр сайхан өнгөрүүлээрэй. Би таны туслах байна. Одоо оройн таван цаг гучин минут болж байна. Мишээ рүү залгаж байна."
x = ids(text)
t0 = time.time()
wf = sess.run(["waveform"], {"input_ids": x, "attention_mask": np.ones_like(x)})[0][0]
dt = time.time() - t0
sr = meta["sample_rate"]
rms = float(np.sqrt(np.mean(wf ** 2)))
print(f"samples={len(wf)} duration={len(wf)/sr:.2f}s rms={rms:.4f} synth_time={dt:.2f}s")
assert len(wf) / sr > 3 and rms > 0.01, "Дуу хэт богино эсвэл чимээгүй байна"

# Урт нь текстийн уртаас хамаарч өөрчлөгдөж байгаа эсэх (динамик хэмжээс зөв экспортлогдсон)
short = ids("Сайн уу")
wf2 = sess.run(["waveform"], {"input_ids": short, "attention_mask": np.ones_like(short)})[0][0]
print(f"short sample duration={len(wf2)/sr:.2f}s")
assert len(wf2) < len(wf) / 3, "Богино текст урт дуу гаргаж байна — экспорт буруу"

pcm = (np.clip(wf, -1, 1) * 32767).astype(np.int16)
with wave.open(wav_out, "wb") as w:
    w.setnchannels(1)
    w.setsampwidth(2)
    w.setframerate(sr)
    w.writeframes(pcm.tobytes())
print("wrote", wav_out)
