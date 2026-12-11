"""Finishing for the Mantle wagon's night pictures: the night grade (bloom from the glowing parts, vignette, a mint tint, faint
scanlines; the designers' grade) and the GIF.

    python mantle_post.py grade <in.png> <out.png>
    python mantle_post.py gif <folder with f00.png ...> <out.gif> [ms per frame, default 100] [width] [how many frames]
"""
import glob
import os
import sys

import numpy as np
from PIL import Image, ImageFilter


def grade(im, bloom=1.0, scan=True):
    a = np.asarray(im.convert("RGB")).astype(np.float32) / 255.0
    lum = a.max(axis=2)
    mask = np.clip((lum - 0.55) / 0.45, 0, 1)[..., None] * a
    m = Image.fromarray((mask * 255).astype(np.uint8))
    glow = np.zeros_like(a)
    for rad, w in ((3, 0.5), (9, 0.55), (22, 0.6)):
        glow += np.asarray(m.filter(ImageFilter.GaussianBlur(rad))).astype(np.float32) / 255.0 * w
    out = 1 - (1 - a) * (1 - np.clip(glow * bloom, 0, 1) * np.array([0.75, 1.0, 0.85]))
    h, w_, _ = out.shape
    yy, xx = np.mgrid[0:h, 0:w_]
    v = 1 - 0.55 * (((xx - w_ / 2) / (w_ / 2)) ** 2 + ((yy - h / 2) / (h / 2)) ** 2) / 2
    out = out * v[..., None]
    out = out * np.array([0.92, 1.0, 0.97]) + np.array([0.004, 0.012, 0.010])
    if scan:
        out[::3] *= 0.94
    return Image.fromarray((np.clip(out, 0, 1) * 255).astype(np.uint8))


def gif(folder, out, ms=100, width=0, count=0):
    frames = []
    files = sorted(glob.glob(os.path.join(folder, "f*.png")))
    for f in files[:count] if count else files:
        im = grade(Image.open(f).convert("RGB"))
        if width:
            im = im.resize((width, round(im.height * width / im.width)), Image.LANCZOS)
        frames.append(im)
    pal = [f.quantize(colors=128, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE) for f in frames]
    pal[0].save(out, save_all=True, append_images=pal[1:], duration=ms, loop=0, optimize=True)
    print(len(frames), "frames,", os.path.getsize(out), "bytes")


if __name__ == "__main__":
    if sys.argv[1] == "grade":
        grade(Image.open(sys.argv[2])).save(sys.argv[3])
    else:
        gif(sys.argv[2], sys.argv[3], int(sys.argv[4]) if len(sys.argv) > 4 else 100, int(sys.argv[5]) if len(sys.argv) > 5 else 0,
            int(sys.argv[6]) if len(sys.argv) > 6 else 0)
