#!/usr/bin/env python3
"""Generate GameCraft's BetterChat-compatible country flag font and Rhea-engine 2D board sprite fonts.

Outputs inside <java_pack_root>/assets/gamecraft/:
  - textures/flags/*.png + font/flags.json      (249 ISO-3166 country flags + Earth flag, PUA 0xE000..0xE6FF)
  - textures/board2d/*.png + font/board2d.json  (Rhea space glyphs 0xF000..0xF017 + 9-game sliced 9px sprite atlases)
"""

from __future__ import annotations

import json
import math
import shutil
import struct
import zlib
from pathlib import Path
from PIL import Image, ImageDraw

SCRIPTS_DIR = Path(__file__).resolve().parent
REF_ASSETS = SCRIPTS_DIR.parent / "src/main/reference-assets"
LICENSES_DIR = SCRIPTS_DIR.parent / "src/main/licenses"
CHESS_2D_DIR = REF_ASSETS / "chess-2d"
FLAGS_SRC_DIR = REF_ASSETS / "flags"

# Exact Rhea spacing PUA table (matches Rhea.java 1:1)
RHEA_SPACES = {
    "\uF000": -1,
    "\uF001": -512, "\uF002": -256, "\uF003": -128, "\uF004": -64, "\uF005": -32,
    "\uF006": -16, "\uF007": -8, "\uF008": -4, "\uF009": -2,
    "\uF00A": 1, "\uF00B": 2, "\uF00C": 4, "\uF00D": 8, "\uF00E": 16,
    "\uF00F": 32, "\uF010": 64, "\uF011": 128, "\uF012": 256, "\uF013": 512,
    "\uF014": -0.5, "\uF015": 0.5, "\uF016": -0.25, "\uF017": 0.25,
}

# Exact Lichess Walnut Palette from Chess-Vs-Gemini (Copy)/render_video.py
LIGHT_SQ = (240, 217, 181, 255)   # #f0d9b5
DARK_SQ = (181, 136, 99, 255)     # #b58863
SEL_LIGHT = (205, 210, 106, 255)  # #cdd26a
SEL_DARK = (170, 162, 58, 255)    # #aaa23a
MOVE_RING = (52, 168, 83, 215)
CAP_RING = (224, 72, 68, 230)

# Deterministic codepoint bases in gamecraft:board2d (matching Board2DGlyphs.java 1:1!)
# Every 18x18 sprite uses 2 consecutive codepoints: (base + idx*2) = top 18x9 strip, (base + idx*2 + 1) = bottom 18x9 strip
CHESS_BG_BASE = 0xE000      # 8 backgrounds (light, dark, selL, selD, moveL, moveD, capL, capD) -> 16 glyphs (E000..E00F)
CHESS_PIECE_BASE = 0xE010   # 12 pieces (P,N,B,R,Q,K,p,n,b,r,q,k) -> 24 glyphs (E010..E027)
CHECKERS_BASE = 0xE030      # 8 sprites (light, dark, selD, moveD, redMan, redKing, blkMan, blkKing) -> 16 glyphs (E030..E03F)
SUDOKU_BASE = 0xE040        # 24 sprites (bg0, bg1, bgSel, clue1..9, play1..9, keyBg, keyBack, keyClr) -> 48 glyphs (E040..E06F)
MONOPOLY_BASE = 0xE070      # 32 sprites -> 64 glyphs (E070..E0AF)
# Every 9x9 sprite uses 1 codepoint (already 9px tall -> 100% clickable!)
LUDO_BASE = 0xE0C0          # 28 single-row 9x9 tiles (E0C0..E0DB)
CHINESE_BASE = 0xE0E0       # 12 single-row 9x9 tiles (E0E0..E0EB)
# Every 20x27 card sprite uses 3 consecutive codepoints: (top, mid, bot) 20x9 strips
UNO_BASE = 0xE100           # 54 cards + 10 extras (back, slot, glow, sel, call, pass, wildR/Y/G/B) = 64 * 3 = 192 glyphs (E100..E1BF)
SOLITAIRE_BASE = 0xE200     # 52 cards + 6 extras (back, slot, glow, sel, cancel, aceSlot) = 58 * 3 = 174 glyphs (E200..E2AD)
BLACKJACK_BASE = 0xE300     # 14 casino action & chip sprites (felt, HIT, STAY, 2X, SPLIT, DEAL, INS, FOLD, $10..$250, REBET) = 14 * 3 = 42 glyphs (E300..E329)


def flag_glyph_for(code: str) -> str:
    if code == "EARTH":
        return chr(0xE6FF)
    if code == "ZZ":
        return chr(0xE6FE)
    return chr(0xE000 + (ord(code[0]) - ord("A")) * 26 + ord(code[1]) - ord("A"))


def make_earth_flag(path: Path) -> None:
    """Centered 3:2 rectangular Earth flag matching BetterChat."""
    width, height, scale = 48, 48, 3
    flag_height, flag_top = 32, 8
    high_width, high_height = width * scale, height * scale
    transparent = (0, 0, 0, 0)
    pixels: list[list[tuple[int, int, int, int]]] = [[transparent] * high_width for _ in range(high_height)]
    for y in range(flag_top * scale, (flag_top + flag_height) * scale):
        shade = (y / scale - flag_top) / max(1, flag_height - 1)
        ocean = (22, 111 + round(shade * 22), 183 + round(shade * 17), 255)
        pixels[y] = [ocean] * high_width

    def polygon(points: tuple[tuple[float, float], ...], color: tuple[int, int, int, int]) -> None:
        pts = tuple((x * 2 / 3, y * 2 / 3 + flag_top) for x, y in points)
        top = max(0, math.floor(min(y for _, y in pts) * scale))
        bottom = min(high_height, math.ceil(max(y for _, y in pts) * scale))
        for py in range(top, bottom):
            scan_y = (py + 0.5) / scale
            crossings: list[float] = []
            for idx, (x1, y1) in enumerate(pts):
                x2, y2 = pts[(idx + 1) % len(pts)]
                if (y1 <= scan_y < y2) or (y2 <= scan_y < y1):
                    crossings.append(x1 + (scan_y - y1) * (x2 - x1) / (y2 - y1))
            crossings.sort()
            for idx in range(0, len(crossings) - 1, 2):
                left, right = crossings[idx:idx + 2]
                for px in range(max(0, math.ceil(left * scale - 0.5)), min(high_width, math.ceil(right * scale - 0.5))):
                    pixels[py][px] = color

    land = (83, 177, 91, 255)
    highlight = (104, 195, 102, 255)
    continents = [
        ((9, 13), (12, 9), (18, 7), (22, 8), (26, 10), (28, 13), (26, 16), (24, 17), (23, 21), (20, 23), (18, 21), (16, 18), (12, 17), (10, 15)),
        ((26, 20), (29, 21), (31, 25), (33, 28), (31, 30), (28, 28), (27, 25)),
        ((29, 29), (33, 28), (37, 31), (38, 34), (36, 37), (35, 41), (33, 45), (31, 41), (31, 37), (29, 34), (28, 31)),
        ((28, 7), (31, 5), (34, 6), (34, 9), (32, 11), (29, 10)),
        ((39, 14), (42, 12), (46, 13), (48, 15), (46, 18), (43, 18), (41, 17)),
        ((42, 19), (46, 18), (50, 21), (51, 25), (49, 30), (47, 35), (45, 40), (43, 36), (42, 31), (40, 27), (40, 23)),
        ((47, 14), (50, 11), (55, 9), (61, 10), (66, 12), (69, 15), (66, 18), (62, 18), (60, 20), (56, 18), (53, 21), (50, 20), (48, 18)),
        ((53, 20), (57, 21), (59, 24), (58, 27), (56, 26), (55, 23)),
        ((58, 25), (62, 26), (64, 29), (62, 30), (59, 28)),
        ((60, 34), (64, 33), (68, 35), (67, 38), (64, 40), (61, 38)),
        ((68, 20), (69, 19), (70, 21), (69, 23)),
        ((49, 35), (50, 36), (49, 39), (48, 38)),
    ]
    for shape in continents:
        polygon(shape, land)
    polygon(((12, 11), (18, 9), (23, 10), (25, 12), (21, 13), (17, 12)), highlight)
    polygon(((43, 21), (46, 20), (48, 23), (47, 27), (45, 30), (44, 26)), highlight)
    polygon(((52, 12), (57, 11), (62, 12), (65, 14), (60, 14), (56, 15)), highlight)

    final = [
        [tuple(sum(pixels[y * scale + dy][x * scale + dx][c] for dy in range(scale) for dx in range(scale)) // (scale * scale) for c in range(4))
         for x in range(width)]
        for y in range(height)
    ]
    raw = b"".join(b"\x00" + bytes(c for px in row for c in px) for row in final)

    def chunk(name: bytes, data: bytes) -> bytes:
        body = name + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

    png = (b"\x89PNG\r\n\x1a\n"
           + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
           + chunk(b"IDAT", zlib.compress(raw, 9))
           + chunk(b"IEND", b""))
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(png)


def draw_pixel_text(draw: ImageDraw.ImageDraw, text: str, cx: float, cy: float, scale: int,
                    color: tuple[int, ...], shadow: tuple[int, ...] | None = None) -> None:
    font5x7 = {
        "0": ("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        "1": ("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        "2": ("01110", "10001", "00001", "00110", "01000", "10000", "11111"),
        "3": ("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
        "4": ("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        "5": ("11111", "10000", "10000", "11110", "00001", "00001", "11110"),
        "6": ("01110", "10000", "10000", "11110", "10001", "10001", "01110"),
        "7": ("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        "8": ("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        "9": ("01110", "10001", "10001", "01111", "00001", "00001", "01110"),
        "A": ("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
        "B": ("11110", "10001", "10001", "11110", "10001", "10001", "11110"),
        "C": ("01111", "10000", "10000", "10000", "10000", "10000", "01111"),
        "D": ("11110", "10001", "10001", "10001", "10001", "10001", "11110"),
        "E": ("11111", "10000", "10000", "11110", "10000", "10000", "11111"),
        "F": ("11111", "10000", "10000", "11110", "10000", "10000", "10000"),
        "G": ("01111", "10000", "10000", "10111", "10001", "10001", "01111"),
        "H": ("10001", "10001", "10001", "11111", "10001", "10001", "10001"),
        "I": ("01110", "00100", "00100", "00100", "00100", "00100", "01110"),
        "J": ("00111", "00010", "00010", "00010", "10010", "10010", "01100"),
        "K": ("10001", "10010", "10100", "11000", "10100", "10010", "10001"),
        "L": ("10000", "10000", "10000", "10000", "10000", "10000", "11111"),
        "M": ("10001", "11011", "10101", "10001", "10001", "10001", "10001"),
        "N": ("10001", "11001", "10101", "10011", "10001", "10001", "10001"),
        "O": ("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
        "P": ("11110", "10001", "10001", "11110", "10000", "10000", "10000"),
        "Q": ("01110", "10001", "10001", "10001", "10101", "10010", "01101"),
        "R": ("11110", "10001", "10001", "11110", "10100", "10010", "10001"),
        "S": ("01111", "10000", "10000", "01110", "00001", "00001", "11110"),
        "T": ("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
        "U": ("10001", "10001", "10001", "10001", "10001", "10001", "01110"),
        "V": ("10001", "10001", "10001", "10001", "10001", "01010", "00100"),
        "W": ("10001", "10001", "10001", "10101", "10101", "11011", "10001"),
        "X": ("10001", "01010", "00100", "00100", "00100", "01010", "10001"),
        "Y": ("10001", "01010", "00100", "00100", "00100", "00100", "00100"),
        "Z": ("11111", "00001", "00010", "00100", "01000", "10000", "11111"),
        "?": ("01110", "10001", "00010", "00100", "00100", "00000", "00100"),
        "$": ("00100", "01111", "10100", "01110", "00101", "11110", "00100"),
        "!": ("00100", "00100", "00100", "00100", "00100", "00000", "00100"),
        "-": ("00000", "00000", "00000", "11111", "00000", "00000", "00000"),
        "+": ("00000", "00100", "00100", "11111", "00100", "00100", "00000"),
    }
    text = text.upper()
    total_w = len(text) * 6 * scale - scale
    start_x = cx - total_w / 2
    start_y = cy - 3.5 * scale
    for idx, ch in enumerate(text):
        pattern = font5x7.get(ch)
        if not pattern:
            continue
        gx = start_x + idx * 6 * scale
        for r, row in enumerate(pattern):
            for c, bit in enumerate(row):
                if bit != "1":
                    continue
                x0 = int(round(gx + c * scale))
                y0 = int(round(start_y + r * scale))
                if shadow is not None:
                    draw.rectangle((x0 + scale // 2 + 1, y0 + scale // 2 + 1, x0 + scale + 1, y0 + scale + 1), fill=shadow)
                draw.rectangle((x0, y0, x0 + scale - 1, y0 + scale - 1), fill=color)


def pack_atlas(sprites: list[Image.Image], strip_rows: int, base_cp: int, cols: int,
               out_path: Path, mc_file: str) -> dict:
    """Slice each sprite horizontally into `strip_rows` strips of equal height and pack into a grid PNG atlas.

    Each sprite i gets consecutive codepoints base_cp + i*strip_rows + s (for s in 0..strip_rows-1).
    Each strip has exact dialog height=9, ascent=8 so adjacent rows tile seamlessly with zero dead click zones.
    """
    assert sprites
    sw, sh = sprites[0].size
    assert sh % strip_rows == 0
    strip_h = sh // strip_rows
    strips: list[tuple[int, Image.Image]] = []
    for idx, img in enumerate(sprites):
        if img.size != (sw, sh):
            img = img.resize((sw, sh), Image.Resampling.LANCZOS)
        for s in range(strip_rows):
            cp = base_cp + idx * strip_rows + s
            crop = img.crop((0, s * strip_h, sw, (s + 1) * strip_h)).copy()
            # Lock Minecraft BitmapProvider.getActualGlyphWidth() == sw for every strip cell!
            # Minecraft scans from x = sw - 1 leftward for the first pixel with alpha != 0 and
            # computes advance = (int)(0.5 + actualWidth * scale) + 1. Placing an invisible
            # alpha=1 pixel in the rightmost column guarantees exact full-tile advance width on
            # centered sprites (chess pieces, checkers, sudoku digits, tokens, rounded cards)
            # while Minecraft's text.fsh shader (if color.a < 0.1 discard) keeps it 100% invisible.
            if all(crop.getpixel((sw - 1, py))[3] == 0 for py in range(strip_h)):
                crop.putpixel((sw - 1, 0), (0, 0, 0, 1))
            strips.append((cp, crop))

    rows = math.ceil(len(strips) / cols)
    atlas = Image.new("RGBA", (cols * sw, rows * strip_h), (0, 0, 0, 0))
    char_rows: list[str] = []
    for r in range(rows):
        row_chars = []
        for c in range(cols):
            i = r * cols + c
            if i < len(strips):
                cp, tile = strips[i]
                atlas.paste(tile, (c * sw, r * strip_h))
                row_chars.append(chr(cp))
            else:
                row_chars.append("\u0000")
        char_rows.append("".join(row_chars))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    atlas.save(out_path, optimize=True)
    return {
        "type": "bitmap",
        "file": mc_file,
        "ascent": 7,
        "height": 9,
        "chars": char_rows,
    }


def make_flags_font(java_dir: Path) -> int:
    """Copy BetterChat's 249 Twemoji flag PNGs + Earth flag and emit assets/gamecraft/font/flags.json."""
    dst_flags = java_dir / "assets/gamecraft/textures/flags"
    dst_flags.mkdir(parents=True, exist_ok=True)
    providers: list[dict] = []
    count = 0
    if FLAGS_SRC_DIR.is_dir():
        for png in sorted(FLAGS_SRC_DIR.glob("*.png")):
            stem = png.stem.lower()
            shutil.copy2(png, dst_flags / f"{stem}.png")
            if len(stem) == 2 and stem.isalpha():
                providers.append({
                    "type": "bitmap",
                    "file": f"gamecraft:flags/{stem}.png",
                    "ascent": 7,
                    "height": 8,
                    "chars": [flag_glyph_for(stem.upper())],
                })
                count += 1
    earth_dst = dst_flags / "earth.png"
    if not earth_dst.is_file():
        make_earth_flag(earth_dst)
    providers.append({
        "type": "bitmap", "file": "gamecraft:flags/earth.png", "ascent": 7, "height": 8,
        "chars": [flag_glyph_for("EARTH")],
    })
    providers.append({
        "type": "bitmap", "file": "gamecraft:flags/earth.png", "ascent": 7, "height": 8,
        "chars": [flag_glyph_for("ZZ")],
    })

    font_path = java_dir / "assets/gamecraft/font/flags.json"
    font_path.parent.mkdir(parents=True, exist_ok=True)
    font_path.write_text(json.dumps({"providers": providers}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    # Copy CC BY 4.0 Twemoji license notice into the pack
    for notice_name in ("BetterChat-Twemoji-NOTICE.md", "Twemoji-CC-BY-4.0.txt"):
        src = LICENSES_DIR / notice_name
        if src.is_file():
            dst = java_dir / "LICENSES" / notice_name
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, dst)
    return count


def _chess_bg_sprites() -> list[Image.Image]:
    # 72x72 (4x supersampled for 18x18 dialog square -> two 72x36 strips)
    S = 72
    out: list[Image.Image] = []
    specs = [
        (LIGHT_SQ, None),
        (DARK_SQ, None),
        (SEL_LIGHT, "sel"),
        (SEL_DARK, "sel"),
        (LIGHT_SQ, "move"),
        (DARK_SQ, "move"),
        (LIGHT_SQ, "cap"),
        (DARK_SQ, "cap"),
    ]
    for base, kind in specs:
        img = Image.new("RGBA", (S, S), base)
        d = ImageDraw.Draw(img)
        if kind == "sel":
            d.rectangle((2, 2, S - 3, S - 3), outline=(255, 232, 102, 255), width=4)
        elif kind == "move":
            d.ellipse((S // 2 - 12, S // 2 - 12, S // 2 + 12, S // 2 + 12), fill=MOVE_RING)
        elif kind == "cap":
            d.ellipse((5, 5, S - 6, S - 6), outline=CAP_RING, width=6)
        out.append(img)
    return out


def _chess_piece_sprites() -> list[Image.Image]:
    S = 72
    order = [
        "chess-white-pawn", "chess-white-knight", "chess-white-bishop",
        "chess-white-rook", "chess-white-queen", "chess-white-king",
        "chess-black-pawn", "chess-black-knight", "chess-black-bishop",
        "chess-black-rook", "chess-black-queen", "chess-black-king",
    ]
    out: list[Image.Image] = []
    for name in order:
        p = CHESS_2D_DIR / f"{name}.png"
        if p.is_file():
            im = Image.open(p).convert("RGBA").resize((S, S), Image.Resampling.LANCZOS)
        else:
            im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
            d = ImageDraw.Draw(im)
            fill = (245, 240, 225, 255) if "white" in name else (40, 42, 48, 255)
            d.ellipse((12, 12, S - 12, S - 12), fill=fill, outline=(180, 160, 120, 255), width=3)
        out.append(im)
    return out


def _checkers_sprites() -> list[Image.Image]:
    S = 72
    light = (232, 212, 178, 255)
    dark = (122, 68, 44, 255)
    out: list[Image.Image] = []
    # 0: light, 1: dark, 2: selected dark, 3: move dark
    for bg, kind in ((light, None), (dark, None), ((176, 154, 48, 255), "sel"), (dark, "move")):
        img = Image.new("RGBA", (S, S), bg)
        d = ImageDraw.Draw(img)
        if kind == "sel":
            d.rectangle((2, 2, S - 3, S - 3), outline=(255, 226, 92, 255), width=4)
        elif kind == "move":
            d.ellipse((S // 2 - 12, S // 2 - 12, S // 2 + 12, S // 2 + 12), fill=MOVE_RING)
        out.append(img)
    # 4: red man, 5: red king, 6: black man, 7: black king
    for body, rim, king in (
        ((206, 48, 48, 255), (244, 118, 108, 255), False),
        ((206, 48, 48, 255), (255, 212, 64, 255), True),
        ((42, 45, 54, 255), (128, 134, 148, 255), False),
        ((42, 45, 54, 255), (255, 212, 64, 255), True),
    ):
        img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        d = ImageDraw.Draw(img)
        d.ellipse((9, 12, S - 9, S - 6), fill=(0, 0, 0, 110))
        d.ellipse((9, 8, S - 9, S - 10), fill=body, outline=rim, width=4)
        d.ellipse((17, 16, S - 17, S - 18), outline=rim, width=2)
        if king:
            d.polygon(((22, 44), (26, 26), (36, 36), (46, 26), (50, 44)), fill=(255, 216, 74, 255), outline=(120, 82, 16, 255))
        out.append(img)
    return out


def _sudoku_sprites() -> list[Image.Image]:
    S = 72
    out: list[Image.Image] = []
    # 0: light cell, 1: alt 3x3 tint cell, 2: selected cell
    for bg, border in (
        ((244, 240, 228, 255), (156, 148, 134, 255)),
        ((224, 232, 242, 255), (138, 152, 170, 255)),
        ((255, 236, 153, 255), (235, 168, 32, 255)),
    ):
        img = Image.new("RGBA", (S, S), bg)
        d = ImageDraw.Draw(img)
        d.rectangle((0, 0, S - 1, S - 1), outline=border, width=3)
        out.append(img)
    # 3..11: clue digits 1..9 (dark charcoal)
    for n in range(1, 10):
        img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        d = ImageDraw.Draw(img)
        d.rectangle((4, 4, S - 5, S - 5), fill=(46, 52, 64, 34))
        draw_pixel_text(d, str(n), S / 2, S / 2, 6, (28, 32, 40, 255))
        out.append(img)
    # 12..20: player digits 1..9 (vibrant royal blue)
    for n in range(1, 10):
        img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        d = ImageDraw.Draw(img)
        draw_pixel_text(d, str(n), S / 2, S / 2, 6, (30, 114, 228, 255), shadow=(180, 210, 250, 255))
        out.append(img)
    # 21: keypad button bg, 22: keypad cancel/back, 23: keypad clear
    for bg, lbl, fg in (
        ((46, 58, 76, 255), "", (255, 255, 255, 255)),
        ((178, 52, 52, 255), "X", (255, 245, 245, 255)),
        ((76, 86, 104, 255), "-", (235, 240, 248, 255)),
    ):
        img = Image.new("RGBA", (S, S), bg)
        d = ImageDraw.Draw(img)
        d.rectangle((2, 2, S - 3, S - 3), outline=(220, 228, 240, 180), width=3)
        if lbl:
            draw_pixel_text(d, lbl, S / 2, S / 2, 6, fg)
        out.append(img)
    return out


def _ludo_sprites() -> list[Image.Image]:
    # 36x36 (4x supersampled for 9x9 single-row tile)
    S = 36
    out: list[Image.Image] = []
    red, yel, blu, grn = (214, 54, 54, 255), (236, 192, 42, 255), (48, 122, 218, 255), (48, 168, 78, 255)
    # 0: white track, 1: star safe, 2..5: yards R/Y/B/G, 6..9: home cols R/Y/B/G, 10..13: yard pads R/Y/B/G, 14: center home
    def tile(fill, border=(130, 130, 130, 255)):
        im = Image.new("RGBA", (S, S), fill)
        ImageDraw.Draw(im).rectangle((0, 0, S - 1, S - 1), outline=border, width=2)
        return im

    out.append(tile((244, 242, 236, 255), (176, 172, 164, 255)))  # 0 track
    star = tile((250, 238, 184, 255), (206, 168, 48, 255))
    ImageDraw.Draw(star).polygon(((18, 5), (21, 14), (31, 14), (23, 20), (26, 30), (18, 24), (10, 30), (13, 20), (5, 14), (15, 14)),
                                 fill=(218, 162, 24, 255))
    out.append(star)  # 1 safe star
    for col in (red, yel, blu, grn):
        out.append(tile(col, (40, 40, 40, 120)))  # 2..5 yards
    for col in (red, yel, blu, grn):
        im = tile((248, 248, 248, 255), (150, 150, 150, 255))
        ImageDraw.Draw(im).rectangle((4, 4, S - 5, S - 5), fill=col)
        out.append(im)  # 6..9 home stretch
    for col in (red, yel, blu, grn):
        im = tile((246, 244, 240, 255), (120, 120, 120, 255))
        ImageDraw.Draw(im).ellipse((6, 6, S - 7, S - 7), fill=col, outline=(255, 255, 255, 255), width=2)
        out.append(im)  # 10..13 yard pads
    center = Image.new("RGBA", (S, S), (242, 220, 124, 255))
    cd = ImageDraw.Draw(center)
    cd.polygon(((0, 0), (S, 0), (S // 2, S // 2)), fill=yel)
    cd.polygon(((S, 0), (S, S), (S // 2, S // 2)), fill=blu)
    cd.polygon(((S, S), (0, S), (S // 2, S // 2)), fill=grn)
    cd.polygon(((0, S), (0, 0), (S // 2, S // 2)), fill=red)
    cd.rectangle((0, 0, S - 1, S - 1), outline=(60, 50, 40, 255), width=2)
    out.append(center)  # 14 center home

    # 15..18: tokens R/Y/B/G
    for col in (red, yel, blu, grn):
        im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        d.ellipse((5, 5, S - 6, S - 6), fill=col, outline=(255, 255, 255, 255), width=3)
        d.ellipse((11, 11, S - 12, S - 12), fill=(255, 255, 255, 190))
        out.append(im)
    # 19: legal highlight ring, 20: roll pad glow
    for ring_col in ((255, 224, 56, 255), (72, 230, 128, 255)):
        im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        ImageDraw.Draw(im).ellipse((2, 2, S - 3, S - 3), outline=ring_col, width=4)
        out.append(im)
    # 21..26: dice faces 1..6
    pips = {
        1: [(18, 18)],
        2: [(11, 11), (25, 25)],
        3: [(10, 10), (18, 18), (26, 26)],
        4: [(11, 11), (25, 11), (11, 25), (25, 25)],
        5: [(10, 10), (26, 10), (18, 18), (10, 26), (26, 26)],
        6: [(11, 9), (25, 9), (11, 18), (25, 18), (11, 27), (25, 27)],
    }
    for face in range(1, 7):
        im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        d.rounded_rectangle((2, 2, S - 3, S - 3), radius=6, fill=(252, 250, 244, 255), outline=(44, 46, 52, 255), width=3)
        for px, py in pips[face]:
            d.ellipse((px - 3, py - 3, px + 3, py + 3), fill=(32, 34, 42, 255))
        out.append(im)
    # 27: dark border bg
    out.append(tile((34, 42, 38, 255), (34, 42, 38, 255)))
    return out


def _chinese_sprites() -> list[Image.Image]:
    S = 36
    out: list[Image.Image] = []
    # 0: board background wood, 1: empty star hole
    bg = Image.new("RGBA", (S, S), (46, 36, 28, 255))
    out.append(bg)
    hole = Image.new("RGBA", (S, S), (46, 36, 28, 255))
    ImageDraw.Draw(hole).ellipse((7, 7, S - 8, S - 8), fill=(86, 68, 52, 255), outline=(140, 116, 86, 255), width=2)
    out.append(hole)
    # 2..7: 6 marble colors
    marble_colors = [
        (220, 56, 56, 255), (240, 200, 48, 255), (56, 132, 232, 255),
        (56, 184, 88, 255), (168, 86, 224, 255), (238, 132, 44, 255),
    ]
    for col in marble_colors:
        im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        d.ellipse((5, 5, S - 6, S - 6), fill=col, outline=(255, 255, 255, 210), width=2)
        d.ellipse((10, 9, 17, 16), fill=(255, 255, 255, 190))
        out.append(im)
    # 8: selected gold ring, 9: legal hop green dot, 10: cancel button, 11: subtle center star felt
    sel = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(sel).ellipse((2, 2, S - 3, S - 3), outline=(255, 222, 62, 255), width=4)
    out.append(sel)
    hop = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(hop).ellipse((8, 8, S - 9, S - 9), fill=(72, 216, 112, 230), outline=(255, 255, 255, 220), width=2)
    out.append(hop)
    cnl = Image.new("RGBA", (S, S), (180, 54, 54, 255))
    draw_pixel_text(ImageDraw.Draw(cnl), "X", S / 2, S / 2, 3, (255, 255, 255, 255))
    out.append(cnl)
    out.append(Image.new("RGBA", (S, S), (58, 46, 36, 255)))
    return out


def _monopoly_sprites() -> list[Image.Image]:
    S = 72
    out: list[Image.Image] = []
    # 0..3: corners GO, JAIL, FREE, GOTO
    for bg, lbl, fg in (
        ((232, 246, 232, 255), "GO", (200, 42, 42, 255)),
        ((244, 230, 212, 255), "JAIL", (184, 86, 28, 255)),
        ((232, 242, 250, 255), "FREE", (36, 108, 186, 255)),
        ((248, 226, 226, 255), "GO2J", (176, 36, 36, 255)),
    ):
        im = Image.new("RGBA", (S, S), bg)
        d = ImageDraw.Draw(im)
        d.rectangle((0, 0, S - 1, S - 1), outline=(44, 52, 48, 255), width=3)
        draw_pixel_text(d, lbl, S / 2, S / 2, 3, fg)
        out.append(im)
    # 4..11: 8 property color-group tiles
    group_cols = [
        (140, 82, 46, 255), (138, 206, 238, 255), (212, 68, 152, 255), (238, 138, 36, 255),
        (222, 46, 46, 255), (242, 216, 46, 255), (42, 168, 86, 255), (38, 76, 188, 255),
    ]
    for col in group_cols:
        im = Image.new("RGBA", (S, S), (240, 246, 238, 255))
        d = ImageDraw.Draw(im)
        d.rectangle((0, 0, S - 1, S - 1), outline=(52, 62, 56, 255), width=3)
        d.rectangle((3, 3, S - 4, 22), fill=col)
        out.append(im)
    # 12..15: railroad, chance, chest, tax
    for bg, lbl, fg in (
        ((226, 230, 236, 255), "RR", (38, 42, 50, 255)),
        ((252, 236, 202, 255), "?", (216, 104, 24, 255)),
        ((216, 238, 252, 255), "CH", (34, 120, 198, 255)),
        ((244, 222, 222, 255), "$", (176, 44, 44, 255)),
    ):
        im = Image.new("RGBA", (S, S), bg)
        d = ImageDraw.Draw(im)
        d.rectangle((0, 0, S - 1, S - 1), outline=(52, 62, 56, 255), width=3)
        draw_pixel_text(d, lbl, S / 2, S / 2, 4, fg)
        out.append(im)
    # 16: center green felt, 17: mini house marker
    out.append(Image.new("RGBA", (S, S), (196, 226, 196, 255)))
    house = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    hd = ImageDraw.Draw(house)
    hd.polygon(((44, 18), (56, 8), (68, 18)), fill=(34, 152, 66, 255), outline=(20, 80, 36, 255))
    hd.rectangle((47, 18, 65, 28), fill=(46, 182, 82, 255), outline=(20, 80, 36, 255))
    out.append(house)
    # 18..23: 6 player tokens
    tcols = [(224, 52, 52, 255), (48, 126, 232, 255), (242, 202, 44, 255),
             (48, 184, 86, 255), (244, 244, 248, 255), (168, 78, 224, 255)]
    for idx, col in enumerate(tcols):
        im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        ox = (idx % 3 - 1) * 14
        oy = (idx // 3) * 14 + 6
        d.ellipse((24 + ox, 26 + oy, 48 + ox, 50 + oy), fill=col, outline=(24, 26, 30, 255), width=3)
        out.append(im)
    # 24..29: dice 1..6 (72x72)
    pips = {
        1: [(36, 36)],
        2: [(22, 22), (50, 50)],
        3: [(20, 20), (36, 36), (52, 52)],
        4: [(22, 22), (50, 22), (22, 50), (50, 50)],
        5: [(20, 20), (52, 20), (36, 36), (20, 52), (52, 52)],
        6: [(22, 18), (50, 18), (22, 36), (50, 36), (22, 54), (50, 54)],
    }
    for face in range(1, 7):
        im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        d.rounded_rectangle((6, 6, S - 7, S - 7), radius=10, fill=(252, 250, 244, 255), outline=(44, 46, 52, 255), width=4)
        for px, py in pips[face]:
            d.ellipse((px - 5, py - 5, px + 5, py + 5), fill=(32, 34, 42, 255))
        out.append(im)
    # 30: BUY pad, 31: END/SKIP pad
    for bg, lbl in (((46, 168, 76, 255), "BUY"), ((212, 138, 36, 255), "END")):
        im = Image.new("RGBA", (S, S), bg)
        d = ImageDraw.Draw(im)
        d.rectangle((2, 2, S - 3, S - 3), outline=(255, 255, 255, 220), width=3)
        draw_pixel_text(d, lbl, S / 2, S / 2, 3, (255, 255, 255, 255))
        out.append(im)
    return out


def _card_crop_from_item(item_png: Path, cw: int = 80, ch: int = 108) -> Image.Image:
    """Take a square 128x128 UNO or Solitaire card texture and fit cleanly into a 20:27 card sprite (80x108)."""
    if item_png.is_file():
        src = Image.open(item_png).convert("RGBA")
        bbox = src.getbbox()
        if bbox:
            src = src.crop(bbox)
        card = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
        resized = src.resize((cw - 4, ch - 4), Image.Resampling.LANCZOS)
        card.paste(resized, (2, 2), resized)
        return card
    im = Image.new("RGBA", (cw, ch), (44, 52, 62, 255))
    ImageDraw.Draw(im).rounded_rectangle((2, 2, cw - 3, ch - 3), radius=6, outline=(220, 224, 232, 255), width=3)
    return im


def _uno_sprites(java_dir: Path) -> list[Image.Image]:
    CW, CH = 80, 108
    tex_dir = java_dir / "assets/gamecraft/textures/item"
    out = [_card_crop_from_item(tex_dir / f"uno-card-{i}.png", CW, CH) for i in range(54)]
    # 54: draw pile / back
    out.append(_card_crop_from_item(tex_dir / "uno-draw-pile.png", CW, CH))
    # 55: empty slot
    slot = Image.new("RGBA", (CW, CH), (22, 46, 32, 180))
    ImageDraw.Draw(slot).rounded_rectangle((4, 4, CW - 5, CH - 5), radius=8, outline=(112, 168, 128, 220), width=3)
    out.append(slot)
    # 56: playable green glow, 57: selected gold glow
    for col in ((82, 236, 124, 255), (255, 220, 64, 255)):
        g = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
        ImageDraw.Draw(g).rounded_rectangle((1, 1, CW - 2, CH - 2), radius=8, outline=col, width=5)
        out.append(g)
    # 58: UNO call, 59: PASS
    for bg, lbl in (((220, 44, 44, 255), "UNO!"), ((88, 98, 116, 255), "PASS")):
        b = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
        d = ImageDraw.Draw(b)
        d.rounded_rectangle((4, 18, CW - 5, CH - 19), radius=10, fill=bg, outline=(255, 232, 120, 255), width=4)
        draw_pixel_text(d, lbl, CW / 2, CH / 2, 3, (255, 255, 255, 255))
        out.append(b)
    # 60..63: Wild R/Y/G/B color pads
    for col, lbl in (
        ((216, 46, 46, 255), "RED"),
        ((232, 188, 32, 255), "YEL"),
        ((46, 168, 76, 255), "GRN"),
        ((44, 118, 218, 255), "BLU"),
    ):
        b = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
        d = ImageDraw.Draw(b)
        d.rounded_rectangle((4, 18, CW - 5, CH - 19), radius=10, fill=col, outline=(255, 255, 255, 240), width=4)
        draw_pixel_text(d, lbl, CW / 2, CH / 2, 3, (255, 255, 255, 255), shadow=(24, 24, 24, 200))
        out.append(b)
    return out


def _solitaire_sprites(java_dir: Path) -> list[Image.Image]:
    CW, CH = 80, 108
    tex_dir = java_dir / "assets/gamecraft/textures/item"
    out = [_card_crop_from_item(tex_dir / f"solitaire-card-{i}.png", CW, CH) for i in range(52)]
    # 52: back/deck, 53: empty slot, 54: legal target glow, 55: selected glow, 56: cancel, 57: foundation A slot
    out.append(_card_crop_from_item(tex_dir / "solitaire-deck.png", CW, CH))
    slot = Image.new("RGBA", (CW, CH), (22, 62, 42, 180))
    ImageDraw.Draw(slot).rounded_rectangle((4, 4, CW - 5, CH - 5), radius=8, outline=(112, 178, 134, 220), width=3)
    out.append(slot)
    for col in ((82, 236, 124, 255), (255, 220, 64, 255)):
        g = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
        ImageDraw.Draw(g).rounded_rectangle((1, 1, CW - 2, CH - 2), radius=8, outline=col, width=5)
        out.append(g)
    cnl = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
    cd = ImageDraw.Draw(cnl)
    cd.rounded_rectangle((4, 18, CW - 5, CH - 19), radius=10, fill=(186, 48, 48, 255), outline=(255, 224, 224, 240), width=4)
    draw_pixel_text(cd, "BACK", CW / 2, CH / 2, 3, (255, 255, 255, 255))
    out.append(cnl)
    ace = Image.new("RGBA", (CW, CH), (26, 72, 48, 210))
    ad = ImageDraw.Draw(ace)
    ad.rounded_rectangle((4, 4, CW - 5, CH - 5), radius=8, outline=(240, 206, 98, 220), width=3)
    draw_pixel_text(ad, "A", CW / 2, CH / 2, 6, (240, 206, 98, 220))
    out.append(ace)
    return out


def _blackjack_sprites() -> list[Image.Image]:
    """14 casino Blackjack action & chip sprites at 80x108 (sliced into 3 strips of 20x9 -> 20x27)."""
    CW, CH = 80, 108
    out: list[Image.Image] = []

    # 0: emerald casino felt card slot
    felt = Image.new("RGBA", (CW, CH), (18, 72, 44, 215))
    fd = ImageDraw.Draw(felt)
    fd.rounded_rectangle((4, 4, CW - 5, CH - 5), radius=8, outline=(212, 175, 55, 220), width=3)
    out.append(felt)

    # 1..7: HIT, STAY, 2X, SPLIT, DEAL, INS, FOLD
    action_specs = [
        ((38, 168, 76, 255), (180, 255, 200, 255), "HIT", 3),
        ((206, 52, 52, 255), (255, 210, 210, 255), "STAY", 2),
        ((222, 168, 32, 255), (255, 245, 190, 255), "2X", 4),
        ((46, 118, 220, 255), (200, 232, 255, 255), "SPLT", 2),
        ((34, 156, 92, 255), (255, 226, 112, 255), "DEAL", 2),
        ((34, 152, 166, 255), (200, 250, 255, 255), "INS", 3),
        ((96, 104, 118, 255), (220, 226, 236, 255), "FOLD", 2),
    ]
    for bg, border, lbl, scale in action_specs:
        b = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
        d = ImageDraw.Draw(b)
        d.rounded_rectangle((4, 16, CW - 5, CH - 17), radius=10, fill=bg, outline=border, width=4)
        draw_pixel_text(d, lbl, CW / 2, CH / 2, scale, (255, 255, 255, 255), shadow=(20, 24, 30, 200))
        out.append(b)

    # 8..12: casino betting chips ($10, $25, $50, $100, $250)
    chip_specs = [
        ((46, 118, 216, 255), "$10", 3),
        ((38, 164, 72, 255), "$25", 3),
        ((212, 52, 52, 255), "$50", 3),
        ((42, 46, 58, 255), "$100", 2),
        ((152, 58, 208, 255), "$250", 2),
    ]
    for col, lbl, scale in chip_specs:
        c = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
        d = ImageDraw.Draw(c)
        d.ellipse((6, 20, CW - 7, CH - 21), fill=col, outline=(255, 255, 255, 255), width=5)
        d.ellipse((14, 28, CW - 15, CH - 29), fill=col, outline=(245, 212, 92, 235), width=3)
        draw_pixel_text(d, lbl, CW / 2, CH / 2, scale, (255, 255, 255, 255), shadow=(18, 20, 26, 220))
        out.append(c)

    # 13: REBET pad
    rb = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
    rd = ImageDraw.Draw(rb)
    rd.rounded_rectangle((4, 16, CW - 5, CH - 17), radius=10, fill=(128, 66, 196, 255), outline=(255, 222, 108, 255), width=4)
    draw_pixel_text(rd, "SAME", CW / 2, CH / 2, 2, (255, 255, 255, 255), shadow=(24, 18, 36, 200))
    out.append(rb)
    return out


def make_board2d_font(java_dir: Path) -> int:
    """Build Rhea space provider + all 9 games' 2D sliced sprite atlases into assets/gamecraft/font/board2d.json."""
    out_dir = java_dir / "assets/gamecraft/textures/board2d"
    out_dir.mkdir(parents=True, exist_ok=True)
    providers: list[dict] = [{"type": "space", "advances": RHEA_SPACES}]

    providers.append(pack_atlas(_chess_bg_sprites(), 2, CHESS_BG_BASE, 8, out_dir / "chess_bg.png", "gamecraft:board2d/chess_bg.png"))
    providers.append(pack_atlas(_chess_piece_sprites(), 2, CHESS_PIECE_BASE, 8, out_dir / "chess_pieces.png", "gamecraft:board2d/chess_pieces.png"))
    providers.append(pack_atlas(_checkers_sprites(), 2, CHECKERS_BASE, 8, out_dir / "checkers.png", "gamecraft:board2d/checkers.png"))
    providers.append(pack_atlas(_sudoku_sprites(), 2, SUDOKU_BASE, 8, out_dir / "sudoku.png", "gamecraft:board2d/sudoku.png"))
    providers.append(pack_atlas(_monopoly_sprites(), 2, MONOPOLY_BASE, 8, out_dir / "monopoly.png", "gamecraft:board2d/monopoly.png"))
    providers.append(pack_atlas(_ludo_sprites(), 1, LUDO_BASE, 7, out_dir / "ludo.png", "gamecraft:board2d/ludo.png"))
    providers.append(pack_atlas(_chinese_sprites(), 1, CHINESE_BASE, 6, out_dir / "chinese.png", "gamecraft:board2d/chinese.png"))

    # Split UNO & Solitaire into compact sheets <= 1024px wide so GPU atlases never complain
    uno = _uno_sprites(java_dir)
    for chunk_idx in range(0, len(uno), 16):
        chunk = uno[chunk_idx:chunk_idx + 16]
        providers.append(pack_atlas(chunk, 3, UNO_BASE + chunk_idx * 3, 8,
                                    out_dir / f"uno_{chunk_idx // 16}.png",
                                    f"gamecraft:board2d/uno_{chunk_idx // 16}.png"))
    sol = _solitaire_sprites(java_dir)
    for chunk_idx in range(0, len(sol), 16):
        chunk = sol[chunk_idx:chunk_idx + 16]
        providers.append(pack_atlas(chunk, 3, SOLITAIRE_BASE + chunk_idx * 3, 8,
                                    out_dir / f"solitaire_{chunk_idx // 16}.png",
                                    f"gamecraft:board2d/solitaire_{chunk_idx // 16}.png"))
    bj = _blackjack_sprites()
    providers.append(pack_atlas(bj, 3, BLACKJACK_BASE, 8,
                                out_dir / "blackjack.png",
                                "gamecraft:board2d/blackjack.png"))

    font_path = java_dir / "assets/gamecraft/font/board2d.json"
    font_path.parent.mkdir(parents=True, exist_ok=True)
    font_path.write_text(json.dumps({"providers": providers}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return len(providers) - 1


def generate_all(java_dir: Path) -> None:
    flags = make_flags_font(java_dir)
    sheets = make_board2d_font(java_dir)
    print(f"Generated GameCraft flags font ({flags} countries + Earth) and Rhea 2D board font ({sheets} sprite sheets).")


if __name__ == "__main__":
    generate_all(SCRIPTS_DIR.parent / "src/main/packs/java-modern")
