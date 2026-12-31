#!/usr/bin/env python3
"""Builds the Beam demo video from the README screenshots.

    python3 docs/video/make_demo.py              # docs/video/beam-demo.mp4           1920x1080
    python3 docs/video/make_demo.py --vertical   # docs/video/beam-demo-vertical.mp4  1080x1920 (Reels, Shorts, TikTok)

Needs Pillow and ffmpeg. No numpy: the soundtrack is synthesized with the standard library.
"""
import array
import math
import os
import subprocess
import sys
import wave

from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
SHOTS = os.path.join(ROOT, "docs", "shots")
VERTICAL = "--vertical" in sys.argv
OUT = os.path.join(HERE, "beam-demo-vertical.mp4" if VERTICAL else "beam-demo.mp4")
TMP_WAV = os.path.join(os.environ.get("KIROCREW_SCRATCH", HERE), "beam-demo-music.wav")

W, H, FPS = (1080, 1920, 30) if VERTICAL else (1920, 1080, 30)
BG1, BG2 = (11, 16, 32), (27, 42, 74)
TEXT, MUTED, ACCENT, CARD = (255, 255, 255), (154, 166, 196), (79, 140, 255), (22, 29, 51)

FONT_BOLD = "/System/Library/Fonts/HelveticaNeue.ttc"
MONO = "/System/Library/Fonts/Menlo.ttc"


def font(size, bold=True):
    try:
        return ImageFont.truetype(FONT_BOLD, size, index=1 if bold else 0)
    except OSError:
        return ImageFont.truetype("/System/Library/Fonts/Supplemental/Arial Bold.ttf", size)


def mono(size):
    return ImageFont.truetype(MONO, size, index=1)


# ---------- easing ----------
def clamp(x, a=0.0, b=1.0):
    return max(a, min(b, x))


def ease_out(t):
    t = clamp(t)
    return 1 - (1 - t) ** 3


def ease_in_out(t):
    t = clamp(t)
    return 4 * t ** 3 if t < 0.5 else 1 - (-2 * t + 2) ** 3 / 2


def fade(t, t_in, t_out, d=0.5):
    """1 between t_in+d and t_out-d, ramps at both ends."""
    return clamp((t - t_in) / d) * clamp((t_out - t) / d)


# ---------- assets ----------
def load(name):
    return Image.open(os.path.join(SHOTS, name)).convert("RGBA")


def rounded(img, r):
    m = Image.new("L", img.size, 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, img.size[0] - 1, img.size[1] - 1), r, fill=255)
    out = img.copy()
    out.putalpha(m)
    return out


def shadow(img, blur=30, alpha=150, grow=10):
    w, h = img.size
    s = Image.new("RGBA", (w + 4 * blur, h + 4 * blur), (0, 0, 0, 0))
    a = img.split()[3].point(lambda v: v * alpha // 255)
    s.paste((0, 0, 0, 255), (2 * blur, 2 * blur + grow), a)
    return s.filter(ImageFilter.GaussianBlur(blur)), 2 * blur


def phone_frame(shot, height):
    """Screenshot inside a dark rounded phone body."""
    sw = int(shot.width * height / shot.height)
    scr = rounded(shot.resize((sw, height), Image.LANCZOS), 34)
    pad = 14
    body = Image.new("RGBA", (sw + 2 * pad, height + 2 * pad), (0, 0, 0, 0))
    ImageDraw.Draw(body).rounded_rectangle((0, 0, body.width - 1, body.height - 1), 46, fill=(8, 10, 18, 255),
                                           outline=(60, 70, 100, 255), width=3)
    body.alpha_composite(scr, (pad, pad))
    return body


def laptop_frame(shot, width):
    """Screenshot inside a simple laptop: lid with bezel, plus a base."""
    sh = int(shot.height * width / shot.width)
    scr = shot.resize((width, sh), Image.LANCZOS)
    bez = 18
    lid = Image.new("RGBA", (width + 2 * bez, sh + 2 * bez), (0, 0, 0, 0))
    ImageDraw.Draw(lid).rounded_rectangle((0, 0, lid.width - 1, lid.height - 1), 22, fill=(16, 18, 26, 255),
                                          outline=(70, 78, 104, 255), width=3)
    lid.alpha_composite(scr, (bez, bez))
    base_h = 22
    out = Image.new("RGBA", (lid.width + 120, lid.height + base_h), (0, 0, 0, 0))
    out.alpha_composite(lid, (60, 0))
    d = ImageDraw.Draw(out)
    d.rounded_rectangle((0, lid.height - 2, out.width - 1, out.height - 1), 10, fill=(150, 156, 172, 255))
    d.rounded_rectangle((out.width // 2 - 90, lid.height - 2, out.width // 2 + 90, lid.height + 8), 5,
                        fill=(110, 116, 132, 255))
    return out


def tv_frame(shot, width):
    sh = int(shot.height * width / shot.width)
    scr = shot.resize((width, sh), Image.LANCZOS)
    bez = 12
    tv = Image.new("RGBA", (width + 2 * bez, sh + 2 * bez + 60), (0, 0, 0, 0))
    d = ImageDraw.Draw(tv)
    d.rounded_rectangle((0, 0, tv.width - 1, sh + 2 * bez - 1), 12, fill=(6, 7, 10, 255),
                        outline=(60, 66, 88, 255), width=3)
    tv.alpha_composite(scr, (bez, bez))
    cx = tv.width // 2
    d.polygon([(cx - 40, sh + 2 * bez), (cx + 40, sh + 2 * bez), (cx + 70, tv.height - 12), (cx - 70, tv.height - 12)],
              fill=(40, 44, 60, 255))
    d.rounded_rectangle((cx - 190, tv.height - 14, cx + 190, tv.height - 1), 6, fill=(56, 60, 80, 255))
    return tv


def make_background():
    bg = Image.new("RGBA", (W, H))
    px = bg.load()
    for y in range(H):
        for x in range(0, W, 4):
            t = (x / W * 0.6 + y / H * 0.4)
            c = tuple(int(BG1[i] + (BG2[i] - BG1[i]) * t) for i in range(3)) + (255,)
            for k in range(4):
                if x + k < W:
                    px[x + k, y] = c
    return bg


def put(frame, img, cx, cy, alpha=1.0, scale=1.0, dy=0, shadowed=True):
    if alpha <= 0.01:
        return
    if scale != 1.0:
        key = (id(img), round(scale, 3))
        scaled = RESIZE_CACHE.get(key)
        if scaled is None:
            if len(RESIZE_CACHE) > 40:
                RESIZE_CACHE.clear(); SHADOW_CACHE.clear()
            scaled = img.resize((max(1, int(img.width * scale)), max(1, int(img.height * scale))), Image.BILINEAR)
            RESIZE_CACHE[key] = scaled
        img = scaled
    if shadowed:
        key = (id(img), img.size)
        if key not in SHADOW_CACHE:
            SHADOW_CACHE[key] = shadow(img)
        s, off = SHADOW_CACHE[key]
        if alpha < 1:
            s = s.copy(); s.putalpha(s.split()[3].point(lambda v: int(v * alpha)))
        frame.alpha_composite(s, (int(cx - img.width / 2 - off), int(cy - img.height / 2 - off + dy)))
    if alpha < 1:
        img = img.copy(); img.putalpha(img.split()[3].point(lambda v: int(v * alpha)))
    frame.alpha_composite(img, (int(cx - img.width / 2), int(cy - img.height / 2 + dy)))


SHADOW_CACHE = {}
RESIZE_CACHE = {}


def text(frame, s, cx, y, f, color, alpha=1.0, anchor="mt"):
    if alpha <= 0.01:
        return
    layer = Image.new("RGBA", frame.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).text((cx, y), s, font=f, fill=color + (int(255 * alpha),), anchor=anchor)
    frame.alpha_composite(layer)


def pill(frame, s, cx, y, f, alpha, fg=TEXT, bg=CARD, pad=(28, 14)):
    if alpha <= 0.01:
        return
    l, t, r, b = f.getbbox(s)
    w, h = r - l + 2 * pad[0], b - t + 2 * pad[1]
    layer = Image.new("RGBA", frame.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    d.rounded_rectangle((cx - w / 2, y, cx + w / 2, y + h), h / 2, fill=bg + (int(235 * alpha),))
    d.text((cx, y + h / 2), s, font=f, fill=fg + (int(255 * alpha),), anchor="mm")
    frame.alpha_composite(layer)


def step_caption(frame, t, t0, t1, num, title, sub):
    a = fade(t, t0, t1, 0.45)
    dy = (1 - ease_out((t - t0) / 0.6)) * 24
    if VERTICAL:
        pill(frame, f"STEP {num}", W / 2, 150 + dy, font(30), a, fg=TEXT, bg=(34, 52, 96), pad=(24, 10))
        text(frame, title, W / 2, 232 + dy, font(62), TEXT, a)
        text(frame, sub, W / 2, 318 + dy, font(31, bold=False), MUTED, a)
        return
    text(frame, f"{num}", 140, 110 + dy, font(40), ACCENT, a, anchor="lt")
    text(frame, title, 200, 100 + dy, font(64), TEXT, a, anchor="lt")
    text(frame, sub, 200, 182 + dy, font(32, bold=False), MUTED, a, anchor="lt")


# Where things go. "dev" = the receiver (laptop, code card); "ph" = the phone. (x, y, scale)
if VERTICAL:
    G = dict(
        title_icon=(540, 720), title_name=880, tagline=["Cast your Android screen,", "with sound, to any screen."],
        tagline_y=1080, s1_mac=(540, 1040, 0.86), dev=(540, 690, 0.66), ph=(540, 1390, 0.86),
        code=(540, 640, 1.0), arrow=((540, 820), (540, 1010), "down"), enc_pill=(540, 1775),
        waves=(965, 600), tv=(540, 1040, 0.86),
    )
else:
    G = dict(
        title_icon=(960, 430), title_name=600, tagline=["Cast your Android screen, with sound, to any screen."],
        tagline_y=790, s1_mac=(960, 640, 0.92), dev=(640, 650, 0.62), ph=(1440, 650, 1.0),
        code=(640, 620, 1.0), arrow=((1010, 620), (1240, 620), "right"), enc_pill=(640, 920),
        waves=(1000, 520), tv=(960, 660, 0.95),
    )


def rings(frame, cx, cy, t, r0=90, r1=260, alpha=1.0):
    layer = Image.new("RGBA", frame.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    for i in range(3):
        f = (t / 2.4 + i / 3) % 1
        r = r0 + (r1 - r0) * f
        a = int((1 - f) * 150 * alpha)
        d.ellipse((cx - r, cy - r, cx + r, cy + r), outline=ACCENT + (a,), width=4)
    frame.alpha_composite(layer)


# ---------- scenes ----------
def main():
    for n in ("phone-home.png", "phone-pair.png", "phone-casting.png", "mac-welcome.png", "tv-welcome.png"):
        if not os.path.exists(os.path.join(SHOTS, n)):
            sys.exit(f"missing screenshot {n}")
    icon = Image.open(os.path.join(ROOT, "docs", "icon.png")).convert("RGBA").resize((240, 240), Image.LANCZOS)
    bg = make_background()
    p_home = phone_frame(load("phone-home.png"), 760)
    p_pair = phone_frame(load("phone-pair.png"), 760)
    p_cast = phone_frame(load("phone-casting.png"), 760)
    mac = laptop_frame(load("mac-welcome.png"), 1000)
    tv = tv_frame(load("tv-welcome.png"), 1100)
    # The Mac mirrors the phone: the phone's casting screen, centered on a black Mac screen.
    screen = Image.new("RGBA", (1600, 1000), (0, 0, 0, 255))
    screen.alpha_composite(load("phone-casting.png").resize((450, 1000), Image.LANCZOS), (575, 0))
    cast_mac = laptop_frame(screen, 1000)
    # Pairing code card, same look as the receivers, with the code the phone types.
    code_card = Image.new("RGBA", (680, 300), (0, 0, 0, 0))
    d = ImageDraw.Draw(code_card)
    d.rounded_rectangle((0, 0, 679, 299), 34, fill=CARD + (255,), outline=(52, 66, 110, 255), width=3)
    d.text((340, 60), "PAIRING CODE", font=font(30), fill=MUTED, anchor="mm")
    d.text((340, 150), "M8QK-VMM9", font=mono(96), fill=TEXT, anchor="mm")
    d.text((340, 240), "Shown on your Mac or TV", font=font(28, False), fill=MUTED, anchor="mm")

    # Scene times (seconds)
    S1, S2, S3, S4, S5, S6, S7, END = 0, 4.5, 10, 15.5, 21, 26, 30.5, 35.5
    total = int(END * FPS)

    ff = subprocess.Popen(
        ["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", f"{W}x{H}",
         "-r", str(FPS), "-i", "-", "-i", TMP_WAV, "-c:v", "libx264", "-preset", "medium", "-crf", "20",
         "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "160k", "-shortest", "-movflags", "+faststart", OUT],
        stdin=subprocess.PIPE)

    for i in range(total):
        t = i / FPS
        fr = bg.copy()

        # 1. Title
        if t < S2:
            a = fade(t, S1, S2, 0.6)
            sc = 0.6 + 0.4 * ease_out(t / 0.9)
            ix, iy = G["title_icon"]
            rings(fr, ix, iy, t, 130, 330, a)
            put(fr, icon, ix, iy, a, sc, shadowed=False)
            text(fr, "Beam", W / 2, G["title_name"], font(150), TEXT, a * clamp((t - 0.5) / 0.6))
            for j, line in enumerate(G["tagline"]):
                text(fr, line, W / 2, G["tagline_y"] + j * 62, font(44, False), MUTED, a * clamp((t - 1.1) / 0.6))

        # 2. Open the receiver
        elif t < S3:
            step_caption(fr, t, S2, S3, "1", "Open Beam on your Mac or TV", "It shows its name and a pairing code.")
            a = fade(t, S2, S3, 0.5)
            k = ease_out((t - S2) / 0.9)
            mx, my, ms = G["s1_mac"]
            put(fr, mac, mx, my + (1 - k) * 80, a, ms + 0.04 * ease_in_out((t - S2) / (S3 - S2)))

        # 3. Phone finds it
        elif t < S4:
            step_caption(fr, t, S3, S4, "2", "Your phone finds it",
                         "Screens on your Wi-Fi show up by themselves." if VERTICAL
                         else "Mac and TV screens on your Wi-Fi show up by themselves.")
            a = fade(t, S3, S4, 0.5)
            k = ease_out((t - S3) / 0.8)
            dx, dy_, ds = G["dev"]
            px, py, ps = G["ph"]
            put(fr, mac, dx - (1 - k) * 60, dy_, a * 0.9, ds)
            put(fr, p_home, px, py + (1 - k) * 120, a, ps)
            pulse = 0.5 + 0.5 * math.sin((t - S3) * 4)
            if t > S3 + 1.2:
                # the MacBook card on the phone screen (offsets measured at scale 1)
                layer = Image.new("RGBA", fr.size, (0, 0, 0, 0))
                ImageDraw.Draw(layer).rounded_rectangle(
                    (px - 147 * ps, py - 220 * ps, px + 147 * ps, py - 146 * ps), 24 * ps,
                    outline=ACCENT + (int(200 * a * pulse),), width=5)
                fr.alpha_composite(layer)

        # 4. Pair once
        elif t < S5:
            step_caption(fr, t, S4, S5, "3", "Pair once with the code",
                         "Type it once. Then it connects by itself." if VERTICAL
                         else "Type it the first time. After that it connects by itself.")
            a = fade(t, S4, S5, 0.5)
            k = ease_out((t - S4) / 0.8)
            cx_, cy_, cs = G["code"]
            px, py, ps = G["ph"]
            put(fr, code_card, cx_, cy_ + (1 - k) * 60, a, cs)
            put(fr, p_pair, px, py + (1 - k) * 120, a, ps)
            if t > S4 + 0.8:
                aa = a * clamp((t - S4 - 0.8) / 0.5)
                (x0, y0), (x1, y1), way = G["arrow"]
                col = ACCENT + (int(230 * aa),)
                layer = Image.new("RGBA", fr.size, (0, 0, 0, 0))
                d = ImageDraw.Draw(layer)
                if way == "right":
                    d.line((x0, y0, x1 - 25, y1), fill=col, width=8)
                    d.polygon([(x1, y1), (x1 - 35, y1 - 22), (x1 - 35, y1 + 22)], fill=col)
                else:
                    d.line((x0, y0, x1, y1 - 25), fill=col, width=8)
                    d.polygon([(x1, y1), (x1 - 22, y1 - 35), (x1 + 22, y1 - 35)], fill=col)
                fr.alpha_composite(layer)
            if t > S4 + 1.0:
                ex, ey = G["enc_pill"]
                pill(fr, "Encrypted end to end  \u2022  AES-256", ex, ey, font(30), fade(t, S4 + 1.0, S5, 0.4),
                     fg=TEXT, bg=(34, 52, 96))

        # 5. Casting
        elif t < S6:
            step_caption(fr, t, S5, S6, "4", "Watch it big, with sound", "Pause, mute or stop from your phone.")
            a = fade(t, S5, S6, 0.5)
            k = ease_out((t - S5) / 0.8)
            dx, dy_, ds = G["dev"]
            px, py, ps = G["ph"]
            put(fr, p_cast, px, py + (1 - k) * 120, a, ps)
            put(fr, cast_mac, dx, dy_, a * 0.98, ds)
            wx, wy = G["waves"]
            layer = Image.new("RGBA", fr.size, (0, 0, 0, 0))
            d = ImageDraw.Draw(layer)
            for j in range(3):
                ph_ = (t * 1.5 + j / 3) % 1
                r = 30 + 50 * ph_
                d.arc((wx - r, wy - r, wx + r, wy + r), -40, 40, fill=ACCENT + (int(220 * (1 - ph_) * a),), width=5)
            fr.alpha_composite(layer)

        # 6. TV
        elif t < S7:
            step_caption(fr, t, S6, S7, "5", "Any TV or monitor",
                         "Plug in an Android TV stick. Open Beam TV." if VERTICAL
                         else "Add an Android TV stick to its HDMI port and open Beam TV.")
            a = fade(t, S6, S7, 0.5)
            k = ease_out((t - S6) / 0.9)
            tx, ty, ts = G["tv"]
            put(fr, tv, tx, ty + (1 - k) * 80, a, ts + 0.03 * ease_in_out((t - S6) / (S7 - S6)))

        # 7. Get it
        else:
            a = fade(t, S7, END + 1, 0.6) * clamp((END - t) / 0.8)
            feats = ["Wi-Fi or USB", "Rotation", "Pause & mute", "Encrypted", "Free & open source"]
            f = font(30)
            if VERTICAL:
                put(fr, icon, W / 2, 470, a, 0.7, shadowed=False)
                text(fr, "Get Beam", W / 2, 600, font(110), TEXT, a)
                rows = [feats[:3], feats[3:]]
                top = 790
            else:
                put(fr, icon, W / 2, 250, a, 0.6, shadowed=False)
                text(fr, "Get Beam", W / 2, 360, font(96), TEXT, a)
                rows = [feats]
                top = 520
            j = 0
            for ri, row in enumerate(rows):
                widths = [f.getbbox(s)[2] - f.getbbox(s)[0] + 56 for s in row]
                x = W / 2 - (sum(widths) + 24 * (len(row) - 1)) / 2
                for s, w_ in zip(row, widths):
                    aa = a * clamp((t - S7 - 0.3 - j * 0.15) / 0.4)
                    pill(fr, s, x + w_ / 2, top + ri * 90, f, aa, fg=TEXT, bg=(34, 52, 96))
                    x += w_ + 24
                    j += 1
            ac = a * clamp((t - S7 - 1.0) / 0.5)
            if VERTICAL:
                pill(fr, "One line installs the Mac app:", W / 2, 1020, font(30, False), ac, fg=MUTED, bg=BG1)
                pill(fr, "curl -fsSL https://raw.githubusercontent.com/", W / 2, 1100, mono(26), ac, fg=TEXT, bg=CARD,
                     pad=(30, 16))
                pill(fr, "eketeUg/beam/main/install.sh | sh", W / 2, 1170, mono(26), ac, fg=TEXT, bg=CARD, pad=(30, 16))
                text(fr, "Mac, phone and TV apps:", W / 2, 1330, font(36, False), MUTED, a * clamp((t - S7 - 1.4) / 0.5))
                text(fr, "github.com/eketeUg/beam", W / 2, 1390, font(66), ACCENT, a * clamp((t - S7 - 1.6) / 0.5))
            else:
                cmd = "curl -fsSL https://raw.githubusercontent.com/eketeUg/beam/main/install.sh | sh"
                pill(fr, cmd, W / 2, 660, mono(26), ac, fg=TEXT, bg=CARD, pad=(34, 20))
                text(fr, "Mac app, phone app and TV app:", W / 2, 790, font(34, False), MUTED, a * clamp((t - S7 - 1.4) / 0.5))
                text(fr, "github.com/eketeUg/beam", W / 2, 840, font(56), ACCENT, a * clamp((t - S7 - 1.6) / 0.5))

        ff.stdin.write(fr.convert("RGBA").tobytes())
        if i % (FPS * 5) == 0:
            print(f"  {t:4.1f}s / {END}s", flush=True)

    ff.stdin.close()
    if ff.wait() != 0:
        sys.exit("ffmpeg failed")
    print("Wrote", OUT)


# ---------- soundtrack ----------
def make_music(path, seconds):
    """Calm, bright pad + plucked arpeggio. I - V - vi - IV in C, 100 bpm."""
    sr = 44100
    n = int(seconds * sr)
    buf = [0.0] * n
    beat = 60 / 100
    chords = [[60, 64, 67], [55, 59, 62], [57, 60, 64], [53, 57, 60]]  # C G Am F
    bar = 4 * beat

    def hz(m):
        return 440 * 2 ** ((m - 69) / 12)

    # pad: one chord per bar, soft sines with slow attack
    t = 0.0
    k = 0
    while t < seconds:
        ch = chords[k % 4]
        s0, s1 = int(t * sr), min(n, int((t + bar + 0.6) * sr))
        for m in ch + [ch[0] - 12]:
            f = hz(m)
            w = 2 * math.pi * f / sr
            for i in range(s0, s1):
                x = (i - s0) / sr
                env = min(1, x / 0.8) * min(1, (bar + 0.6 - x) / 0.8)
                buf[i] += 0.045 * env * (math.sin(w * i) + 0.25 * math.sin(2 * w * i))
        # arpeggio: eighth notes, up an octave
        notes = [ch[0] + 12, ch[1] + 12, ch[2] + 12, ch[1] + 12] * 2
        for j, m in enumerate(notes):
            st = t + j * beat / 2
            if st >= seconds - 0.2:
                break
            f = hz(m)
            w = 2 * math.pi * f / sr
            a0, a1 = int(st * sr), min(n, int((st + 0.9) * sr))
            for i in range(a0, a1):
                x = (i - a0) / sr
                env = math.exp(-x * 5.5) * min(1, x / 0.004)
                buf[i] += 0.07 * env * (math.sin(w * i) + 0.3 * math.sin(3 * w * i) * math.exp(-x * 9))
        t += bar
        k += 1

    # fades and limiting
    fin, fout = int(1.0 * sr), int(2.5 * sr)
    peak = max(1e-9, max(abs(v) for v in buf))
    out = array.array("h")
    for i, v in enumerate(buf):
        g = min(1, i / fin) * min(1, (n - i) / fout)
        out.append(int(max(-1, min(1, v / peak * 0.8 * g)) * 32767))
    with wave.open(path, "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sr)
        wf.writeframes(out.tobytes())


if __name__ == "__main__":
    print("Making music...")
    make_music(TMP_WAV, 35.5)
    print("Rendering video...")
    main()
