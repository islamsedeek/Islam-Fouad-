"""Turns room.py's pictures into the four the app uses: python mix.py car|tall DIR

dark: both lamps out. low: both flames at their lowest. left and right: what each adds at its brightest.
The app shows low + a * left + b * right, where a and b follow the flames.
"""
import sys
import numpy as np
from PIL import Image

mode, folder = sys.argv[1:3]
s = np.load(f"{folder}/{mode}.npz")
room, left, right = s["room"] * .26, s["left"] * 2.3, s["right"] * 2.3
LOW = .03

def screen(x):  # a soft shoulder keeps the wall behind the flames from burning out
    x = np.maximum(x, 0); x = x * (1 + x / 5) / (1 + x * .62)
    return np.where(x <= .0031308, x * 12.92, 1.055 * np.clip(x, 0, 1) ** (1 / 2.4) - .055)

low = screen(room + LOW * (left + right))
pictures = {"dark": screen(room * 1.5), "low": low,
            "left": screen(room + left + LOW * right) - low, "right": screen(room + LOW * left + right) - low}
rng = np.random.default_rng(1)
for name, x in pictures.items():
    x = np.clip(x * 255 + rng.uniform(-.5, .5, x.shape[:2] + (1,)), 0, 255).round().astype(np.uint8)  # dither against bands
    picture = Image.fromarray(x)
    if name in ("left", "right"):  # light is soft: half the size is enough
        picture = picture.resize((picture.width // 2, picture.height // 2), Image.LANCZOS)
    picture.save(f"{folder}/room_{mode}_{name}.webp", quality=88, method=6)
full = np.clip(pictures["low"] + pictures["left"] + pictures["right"], 0, 1)
Image.fromarray((full * 255).astype(np.uint8)).save(f"{folder}/{mode}_full.png")
