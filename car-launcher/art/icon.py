"""Draws the radio app's icon, with its name in Cairo as shapes: python icon.py FONT.ttf OUT.xml (needs fonttools and uharfbuzz)"""
import sys
import uharfbuzz as hb
from fontTools.pens.boundsPen import BoundsPen
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont

NAME, WIDTH, MIDDLE, TOP = "الإذاعة المصرية", 61, 54, 67.5
font = TTFont(sys.argv[1]); glyphs = font.getGlyphSet(); order = font.getGlyphOrder()
buf = hb.Buffer(); buf.add_str(NAME); buf.guess_segment_properties()
hb.shape(hb.Font(hb.Face(hb.Blob.from_file_path(sys.argv[1]))), buf)


def draw(pen, a=1, dx=0, dy=0):
    x = 0
    for info, pos in zip(buf.glyph_infos, buf.glyph_positions):
        glyphs[order[info.codepoint]].draw(TransformPen(pen, (a, 0, 0, -a, dx + a * (x + pos.x_offset), dy - a * pos.y_offset)))
        x += pos.x_advance


bounds = BoundsPen(glyphs); draw(bounds)
l, t, r, b = bounds.bounds
a = WIDTH / (r - l)
path = SVGPathPen(glyphs, ntos=lambda v: f"{v:.2f}".rstrip("0").rstrip(".")); draw(path, a, MIDDLE - a * (l + r) / 2, TOP - a * t)
print("name from", TOP, "to", round(TOP + a * (b - t), 1))
open(sys.argv[2], "w").write(f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Made by art/icon.py. The name is written in Cairo ExtraBold. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <group android:pivotX="54" android:pivotY="56" android:scaleX="0.78" android:scaleY="0.78" android:translateY="-9.5">
        <path android:fillColor="#9A8877" android:pathData="M27 33h54a6 6 0 0 1 6 6v34a6 6 0 0 1-6 6H27a6 6 0 0 1-6-6V39a6 6 0 0 1 6-6z" />
        <path android:fillColor="#2A211A" android:pathData="M28 35.500h52a4.500 4.500 0 0 1 4.500 4.500v32a4.500 4.500 0 0 1-4.500 4.500H28a4.500 4.500 0 0 1-4.500-4.500V40a4.500 4.500 0 0 1 4.500-4.500z" />
        <path android:fillColor="#F2C27A" android:strokeColor="#E6DDD0" android:strokeWidth="1" android:pathData="M29 38.500h50a2.500 2.500 0 0 1 2.500 2.500v14a2.500 2.500 0 0 1-2.500 2.500H29a2.500 2.500 0 0 1-2.500-2.500V41a2.500 2.500 0 0 1 2.500-2.500z" />
        <path android:strokeColor="#2C180D" android:strokeWidth="1.200" android:pathData="M31 45v6M36 48v3M41 45v6M46 48v3M62 45v6M67 48v3M72 45v6M77 48v3" />
        <path android:strokeColor="#D93A10" android:strokeWidth="2.600" android:strokeLineCap="round" android:pathData="M54 42v12" />
        <path android:fillColor="#F4EAD6" android:strokeColor="#B8693C" android:strokeWidth="1.800" android:pathData="M33.500 61.500a5.500 5.500 0 1 0 0.010 0zM74.500 61.500a5.500 5.500 0 1 0 0.010 0z" />
        <path android:fillColor="#F7EBD3" android:pathData="M43 62h22v10H43z" />
        <path android:strokeColor="#A83208" android:strokeWidth="2" android:strokeLineCap="round" android:pathData="M46 70v-2M50 70v-4.500M54 70v-6M58 70v-4M62 70v-2.500" />
    </group>
    <path android:fillColor="#FFF1D2" android:pathData="{path.getCommands()}" />
</vector>
''')
