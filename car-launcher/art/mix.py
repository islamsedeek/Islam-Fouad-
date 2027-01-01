"""Turns room.py's pictures into the four the app uses: python mix.py car|tall DIR [PICTURES.npz OUT_DIR SIZE_OF_LIGHT]

dark: both lamps out. low: both flames at their lowest. left and right: what each adds at its brightest.
The app shows low + a * left + b * right, where a and b follow the flames.
"""
import sys
import numpy as np
from PIL import Image

mode, folder = sys.argv[1:3]
source, out, part = (sys.argv[3:6] + [f"{folder}/{mode}.npz", folder, "1"][len(sys.argv) - 3:])[:3]
s = np.load(source)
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
    if name in ("left", "right") and float(part) < 1:  # saves memory where the pictures are large
        picture = picture.resize((round(picture.width * float(part)), round(picture.height * float(part))), Image.LANCZOS)
    picture.save(f"{out}/room_{mode}_{name}.webp", quality=93, method=6)
full = np.clip(pictures["low"] + pictures["left"] + pictures["right"], 0, 1)
Image.fromarray((full * 255).astype(np.uint8)).save(f"{out}/{mode}_full.png")
