"""Compose docs/media/live-filters-demo.mp4 from on-device renders.

usage: python compose.py <frames_dir> <renders_dir> <out.mp4> plan.json

frames_dir/<clip>/NNN.png          original frames (cropped to 9:16)
renders_dir/<clip>/<look>/NNN.jpg  DemoRenderActivity output (files/out on the phone)

Needs Pillow and ffmpeg on PATH. Fonts: Segoe UI (FONT_DIR, default C:/Windows/Fonts).
See README.md in this folder for the whole pipeline.
"""
import math
import os
import subprocess
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H, FPS = 720, 1280, 25
PINK = (224, 69, 123)
FONT_DIR = os.environ.get("FONT_DIR", r"C:\Windows\Fonts")


def font(name, size):
    return ImageFont.truetype(os.path.join(FONT_DIR, name), size)


F_TITLE = font("seguisb.ttf", 58)
F_SUB = font("segoeui.ttf", 28)
F_NAME = font("seguisb.ttf", 44)
F_CAP = font("seguisb.ttf", 19)
F_PILL = font("seguisb.ttf", 22)
F_BRAND = font("seguisb.ttf", 24)
F_SMALL = font("segoeui.ttf", 22)

FRAMES, OUT = sys.argv[1], sys.argv[2]
_cache = {}


def frame(clip, look, n):
    """Frame n of a look, played forward then backward so short clips can run longer."""
    files = _cache.get((clip, "list"))
    if files is None:
        files = sorted(f for f in os.listdir(os.path.join(FRAMES, clip)) if f.endswith(".png"))
        _cache[(clip, "list")] = files
    count = len(files)
    period = 2 * count - 2
    k = n % period
    if k >= count:
        k = period - k
    name = files[k]
    key = (clip, look, k)
    img = _cache.get(key)
    if img is None:
        if look == "original":
            path = os.path.join(FRAMES, clip, name)
        else:
            path = os.path.join(OUT, clip, look, name.replace(".png", ".jpg"))
        img = Image.open(path).convert("RGB")
        if img.size != (W, H):
            img = img.resize((W, H), Image.LANCZOS)
        if len(_cache) > 900:
            _cache.clear()
            _cache[(clip, "list")] = files
        _cache[key] = img
    return img


def ease(x):
    x = min(1.0, max(0.0, x))
    return x * x * (3 - 2 * x)


def text_w(draw, s, f):
    box = draw.textbbox((0, 0), s, font=f)
    return box[2] - box[0]


def pill(img, x, y, s, f, fill=(0, 0, 0, 150), fg=(255, 255, 255, 255), pad=(18, 8), anchor="lt"):
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    b = d.textbbox((0, 0), s, font=f)
    tw, th = b[2] - b[0], b[3] - b[1]
    w, h = tw + pad[0] * 2, th + pad[1] * 2 + 4
    if anchor[0] == "r":
        x -= w
    elif anchor[0] == "m":
        x -= w // 2
    d.rounded_rectangle((x, y, x + w, y + h), radius=h // 2, fill=fill)
    d.text((x + pad[0] - b[0], y + pad[1] - b[1] + 2), s, font=f, fill=fg)
    img.alpha_composite(layer)


def gradient(h, top_alpha, bottom_alpha, flip=False):
    g = Image.new("L", (1, h))
    for i in range(h):
        t = i / (h - 1)
        g.putpixel((0, i), int(top_alpha + (bottom_alpha - top_alpha) * (t * t)))
    if flip:
        g = g.transpose(Image.FLIP_TOP_BOTTOM)
    return g.resize((W, h))


BOTTOM_SHADE = gradient(520, 0, 225)
TOP_SHADE = gradient(170, 0, 120, flip=True)


def chrome(img, top=True):
    """Shared overlay: soft top/bottom shading and the brand mark."""
    black = Image.new("RGBA", (W, 520), (0, 0, 0, 255))
    black.putalpha(BOTTOM_SHADE)
    img.alpha_composite(black, (0, H - 520))
    if top:
        black = Image.new("RGBA", (W, 170), (0, 0, 0, 255))
        black.putalpha(TOP_SHADE)
        img.alpha_composite(black, (0, 0))
        d = ImageDraw.Draw(img)
        d.ellipse((34, 44, 48, 58), fill=PINK)
        d.text((58, 36), "FaceBeauty", font=F_BRAND, fill=(255, 255, 255, 235))


def wipe(a, b, x):
    """a on the left of x, b on the right, with a thin glowing divider."""
    x = int(round(x))
    out = b.copy()
    if x > 0:
        out.paste(a.crop((0, 0, x, H)), (0, 0))
    out = out.convert("RGBA")
    if 0 < x < W:
        glow = Image.new("RGBA", (24, H), (0, 0, 0, 0))
        gd = ImageDraw.Draw(glow)
        for i in range(12):
            al = int(70 * (1 - i / 12) ** 2)
            gd.line((12 - i, 0, 12 - i, H), fill=(255, 255, 255, al))
            gd.line((12 + i, 0, 12 + i, H), fill=(255, 255, 255, al))
        out.alpha_composite(glow, (x - 12, 0))
        d = ImageDraw.Draw(out)
        d.line((x, 0, x, H), fill=(255, 255, 255, 255), width=3)
    return out


def caption(img, small, big, alpha=1.0, y=H - 190):
    if alpha <= 0:
        return
    alpha = min(1.0, alpha)
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    a = int(255 * alpha)
    spaced = " ".join(small)  # letter-spaced caption
    sw = text_w(d, spaced, F_CAP)
    d.text(((W - sw) // 2, y), spaced, font=F_CAP, fill=(255, 140, 180, a))
    bw = text_w(d, big, F_NAME)
    d.text(((W - bw) // 2, y + 30), big, font=F_NAME, fill=(255, 255, 255, a))
    shadow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    shadow.putalpha(layer.getchannel("A").point(lambda v: v * 3 // 4).filter(ImageFilter.GaussianBlur(6)))
    img.alpha_composite(shadow)
    img.alpha_composite(layer)


def dots(img, n, i, y=H - 70):
    d = ImageDraw.Draw(img)
    gap = 22
    x0 = W // 2 - (n - 1) * gap // 2
    for k in range(n):
        cx = x0 + k * gap
        if k == i:
            d.rounded_rectangle((cx - 12, y - 4, cx + 12, y + 4), radius=4, fill=PINK)
        else:
            d.ellipse((cx - 4, y - 4, cx + 4, y + 4), fill=(255, 255, 255, 110))


def fade(img, a):
    """Fade towards black, a = 0..1 visibility."""
    if a >= 1:
        return img
    return Image.blend(Image.new("RGBA", img.size, (0, 0, 0, 255)), img, max(0.0, a))


def section_fade(img, n, total, k=6):
    a = min(1.0, (n + 1) / k, (total - n) / k)
    return fade(img, a)


# ---------------------------------------------------------------- sections

def title_card(clip, look, seconds=2.2):
    total = int(seconds * FPS)
    for n in range(total):
        base = frame(clip, look, n).filter(ImageFilter.GaussianBlur(10)).convert("RGBA")
        base = Image.blend(base, Image.new("RGBA", (W, H), (10, 10, 14, 255)), 0.55)
        d = ImageDraw.Draw(base)
        t = n / FPS
        a1, a2 = ease(t / 0.6), ease((t - 0.35) / 0.6)
        lift = int(18 * (1 - a1))
        layer = Image.new("RGBA", base.size, (0, 0, 0, 0))
        ld = ImageDraw.Draw(layer)
        ld.ellipse((W // 2 - 9, 470 + lift, W // 2 + 9, 488 + lift), fill=PINK + (int(255 * a1),))
        s = "Live beauty & filters"
        ld.text(((W - text_w(ld, s, F_TITLE)) // 2, 520 + lift), s, font=F_TITLE, fill=(255, 255, 255, int(255 * a1)))
        for j, s in enumerate(["Skin  ·  Reshape  ·  63 filters", "rendered on-device by FaceBeauty"]):
            ld.text(((W - text_w(ld, s, F_SUB)) // 2, 612 + j * 44), s, font=F_SUB,
                    fill=(255, 255, 255, int((215 if j == 0 else 150) * a2)))
        base.alpha_composite(layer)
        yield section_fade(base, n, total)


def before_after(clip, look, start, label="Beauty", seconds=4.4):
    total = int(seconds * FPS)
    for n in range(total):
        t = n / total
        # Original almost fills the frame, the look sweeps in, then settles on a centre split.
        x = W * (0.5 + 0.44 * math.cos(math.pi * 1.5 * ease(t * 1.08)))
        img = wipe(frame(clip, "original", start + n), frame(clip, look, start + n), x)
        chrome(img)
        if x > 150:
            pill(img, 24, 96, "ORIGINAL", F_PILL)
        if W - x > 150:
            pill(img, W - 24, 96, label.upper(), F_PILL, fill=PINK + (230,), anchor="rt")
        caption(img, "LIVE BEAUTY", "Smooth  ·  Whiten  ·  Ruddy", alpha=ease((n - 10) / 12), y=H - 170)
        yield section_fade(img, n, total)


def carousel(clip, looks, start, hold=1.05, move=0.42):
    seg = int((hold + move) * FPS)
    mv = int(move * FPS)
    total = seg * len(looks)
    for n in range(total):
        i, k = divmod(n, seg)
        look, name, family = looks[i]
        cur = frame(clip, look, start + n)
        if i > 0 and k < mv:
            prev_look, prev_name, prev_family = looks[i - 1]
            p = ease(k / mv)
            img = wipe(frame(clip, prev_look, start + n), cur, W * (1 - p))
            img = img.convert("RGBA")
            chrome(img)
            caption(img, prev_family, prev_name, alpha=1 - p * 2)
            caption(img, family, name, alpha=p * 2 - 1)
        else:
            img = cur.convert("RGBA")
            chrome(img)
            caption(img, family, name, alpha=1.0 if i > 0 else ease(k / 8))
        dots(img, len(looks), i)
        yield section_fade(img, n, total, k=5)


def finale(cells, start, seconds=3.2):
    """2x2 grid: [(clip, look, label)]."""
    total = int(seconds * FPS)
    cw, ch = W // 2, H // 2
    for n in range(total):
        img = Image.new("RGBA", (W, H), (0, 0, 0, 255))
        for j, (clip, look, label) in enumerate(cells):
            tile = frame(clip, look, start + n).resize((cw, ch), Image.LANCZOS).convert("RGBA")
            img.alpha_composite(tile, ((j % 2) * cw, (j // 2) * ch))
            pill(img, (j % 2) * cw + cw // 2, (j // 2) * ch + ch - 64, label, F_PILL,
                 fill=(0, 0, 0, 150) if label == "Original" else PINK + (220,), anchor="mt")
        d = ImageDraw.Draw(img)
        d.line((cw, 0, cw, H), fill=(0, 0, 0, 255), width=4)
        d.line((0, ch, W, ch), fill=(0, 0, 0, 255), width=4)
        yield section_fade(img, n, total)


def main():
    import json
    plan = json.load(open(sys.argv[4], encoding="utf-8"))
    out_mp4 = sys.argv[3]
    sections = []
    first = plan["people"][0]
    sections.append(title_card(first["clip"], "original"))
    for person in plan["people"]:
        clip = person["clip"]
        sections.append(before_after(clip, "live_beauty", person.get("start", 0)))
        sections.append(carousel(clip, [tuple(x) for x in person["looks"]], person.get("start", 0) + 110))
    sections.append(finale([tuple(x) for x in plan["finale"]], 0))

    cmd = ["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}",
           "-r", str(FPS), "-i", "-", "-c:v", "libx264", "-preset", "slow", "-crf", "20",
           "-pix_fmt", "yuv420p", "-movflags", "+faststart", out_mp4]
    proc = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    count = 0
    for sec in sections:
        for img in sec:
            proc.stdin.write(img.convert("RGB").tobytes())
            count += 1
    proc.stdin.close()
    proc.wait()
    print("frames", count, "seconds", count / FPS)


if __name__ == "__main__":
    main()
