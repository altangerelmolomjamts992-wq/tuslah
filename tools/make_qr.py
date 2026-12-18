#!/usr/bin/env python3
"""APK татах холбоосоор QR код үүсгэнэ.

Хэрэглээ:  python3 tools/make_qr.py <URL> [гаралт.png]
Шаардлага: pip install "qrcode[pil]"
"""
import sys

import qrcode
from PIL import Image, ImageDraw

url = sys.argv[1]
out = sys.argv[2] if len(sys.argv) > 2 else "qr.png"

qr = qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_M, box_size=12, border=3)
qr.add_data(url)
qr.make(fit=True)
img = qr.make_image(fill_color="#1E5BD8", back_color="white").convert("RGB")

# Доор нь тайлбар бичих
w, h = img.size
canvas = Image.new("RGB", (w, h + 60), "white")
canvas.paste(img, (0, 0))
ImageDraw.Draw(canvas).text((w // 2, h + 25), "Tuslah - scan to install", fill="#333333", anchor="mm")
canvas.save(out)
print(f"QR saved: {out} -> {url}")
