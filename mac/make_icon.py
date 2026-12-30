#!/usr/bin/env python3
"""Draws the Beam icon and builds Beam.icns (needs Pillow + iconutil)."""
import os, subprocess, shutil
from PIL import Image, ImageDraw

S = 1024
img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
# Rounded square with a vertical gradient (deep navy -> blue).
grad = Image.new("RGBA", (S, S))
gp = grad.load()
for y in range(S):
    t = y / S
    c = (int(15 + 50 * t), int(24 + 90 * t), int(56 + 170 * t), 255)
    for x in range(S):
        gp[x, y] = c
mask = Image.new("L", (S, S), 0)
ImageDraw.Draw(mask).rounded_rectangle((60, 60, S - 60, S - 60), radius=210, fill=255)
img.paste(grad, (0, 0), mask)
d = ImageDraw.Draw(img)
# Play triangle.
d.polygon([(500, 300), (500, 724), (820, 512)], fill=(255, 255, 255, 255))
# Two signal arcs on the left.
for r, w in ((240, 34), (330, 34)):
    d.arc((640 - r, 512 - r, 640 + r, 512 + r), start=150, end=210, fill=(255, 255, 255, 170), width=w)

out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "Beam.iconset")
shutil.rmtree(out, ignore_errors=True)
os.makedirs(out)
for sz in (16, 32, 128, 256, 512):
    img.resize((sz, sz), Image.LANCZOS).save(f"{out}/icon_{sz}x{sz}.png")
    img.resize((sz * 2, sz * 2), Image.LANCZOS).save(f"{out}/icon_{sz}x{sz}@2x.png")
subprocess.check_call(["iconutil", "-c", "icns", out, "-o", out.replace(".iconset", ".icns")])
shutil.rmtree(out)
img.resize((512, 512), Image.LANCZOS).save(out.replace(".iconset", "_preview.png"))
print("ok")
