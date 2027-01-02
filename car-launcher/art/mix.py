"""Turns room.py's pictures into the four the app uses: python mix.py car|tall DIR, or clock DIR OUT_DIR

dark: both lamps out. low: both flames at their lowest. left and right: what each adds at its brightest.
The app shows low + a * left + b * right, where a and b follow the flames.
"""
import sys
import numpy as np
from PIL import Image

mode, folder = sys.argv[1:3]
LOW = .03
def screen(x):  # a soft shoulder keeps the wall behind the flames from burning out
    x = np.maximum(x, 0); x = x * (1 + x / 5) / (1 + x * .62)
    return np.where(x <= .0031308, x * 12.92, 1.055 * np.clip(x, 0, 1) ** (1 / 2.4) - .055)

def silver(x):
    """Keeps the clock's face silver in the yellow light of the lamps, with the sheen of turned metal."""
    h, w = x.shape[:2]; scale = w / 460
    dy, dx = np.mgrid[0:h, 0:w]; dx = dx - 230 * scale; dy = dy - (1240 - 1004) * scale
    far = np.hypot(dx, dy) / (136 * scale); angle = np.arctan2(dy, dx)
    inside = np.clip((1.002 - far) * 90, 0, 1)[..., None]
    gray = x @ np.array([.30, .52, .18]); cool = np.stack([gray * 1.04, gray, gray * .93], -1)
    sheen = 1 + .17 * np.cos(2 * (angle + .95)) * np.clip(far * 3, 0, 1) + .05 * np.cos(4 * angle + .6)
    return x * (1 - inside) + (cool * .84 + x * .16) * (1.5 * sheen)[..., None] * inside


def mix(source, prefix, part):
    s = np.load(source)
    if prefix.endswith("room_clock"): s = {k: silver(v) for k, v in s.items()}
    room, left, right = s["room"] * .26, s["left"] * 2.3, s["right"] * 2.3
    low = screen(room + LOW * (left + right))
    pictures = {"dark": screen(room * 1.5), "low": low,
                "left": screen(room + left + LOW * right) - low, "right": screen(room + LOW * left + right) - low}
    rng = np.random.default_rng(1)
    for name, x in pictures.items():
        x = np.clip(x * 255 + rng.uniform(-.5, .5, x.shape[:2] + (1,)), 0, 255).round().astype(np.uint8)  # dither against bands
        picture = Image.fromarray(x)
        if name in ("left", "right") and part < 1:  # saves memory where the pictures are large
            picture = picture.resize((round(picture.width * part), round(picture.height * part)), Image.LANCZOS)
        picture.save(f"{prefix}_{name}.webp", quality=93, method=6)
    return np.clip(pictures["low"] + pictures["left"] + pictures["right"], 0, 1)


if mode == "clock":  # python mix.py clock DIR OUT_DIR
    out = sys.argv[3]
    for name, part in (("wall", .5), ("front", .6), ("clock", 1)): mix(f"{folder}/{name}.npz", f"{out}/room_{name}", part)
    s = np.load(f"{folder}/pendulum.npz")
    light = s["room"] * .26 + 2.3 * .8 * (s["left"] + s["right"]); alpha = s["room"][..., 3:]
    x = np.concatenate([screen(light[..., :3] / np.maximum(alpha, 1e-3)), alpha], -1)
    Image.fromarray((np.clip(x, 0, 1) * 255).round().astype(np.uint8)).save(f"{out}/pendulum.webp", quality=95, method=6)
else:
    full = mix(f"{folder}/{mode}.npz", f"{folder}/room_{mode}", 1)
    Image.fromarray((full * 255).astype(np.uint8)).save(f"{folder}/{mode}_full.png")
