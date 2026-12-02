#!/usr/bin/env python3
"""Regenerate modern Java 1.21.11–26.3 GameCraft models, item definitions, and 1:1 aligned textures."""

from __future__ import annotations

import json
import math
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1] / "src/main/packs"
REFERENCE_MODELS = ROOT.parent / "reference-models/wanna-play-chess"
THIRD_PARTY_NOTICE = ROOT.parent / "licenses/WannaPlayChess-MIT.txt"
TWEMOJI_NOTICE = ROOT.parent / "licenses/BetterChat-Twemoji-NOTICE.md"
TWEMOJI_LICENSE = ROOT.parent / "licenses/Twemoji-CC-BY-4.0.txt"
ROULETTE_TEXTURES = ROOT.parent / "reference-assets/roulette"
CLIENT_MOD_TARGETS = ("fabric-1.21.11", "fabric-26.1.2", "fabric-26.2", "fabric-26.3")
NEOFORGE_MOD_TARGETS = ("neoforge-1.21.11", "neoforge-26.1.2", "neoforge-26.2", "neoforge-26.3")

# World tabletop geometry: all games use a 3.0m x 3.0m table mapped 1:1 to a 256x256 texture.
TABLE_METERS = 3.0
TABLE_TEX = 256
PX_PER_METER = TABLE_TEX / TABLE_METERS  # 85.333333 px/m
BORDER_PX = 16  # 16 / 256 * 3.0 = 0.1875m wooden frame => inner playable area [-1.3125m, +1.3125m]

# Chinese Checkers shared world spacing (in meters)
HEX_SPACING = 0.095


def m_to_px(coord_m: float) -> float:
    """Convert table-relative meters [-1.50..+1.50] to exact pixel coordinates [0..256]."""
    return TABLE_TEX / 2.0 + coord_m * PX_PER_METER


def draw_star_arm(direction: int) -> list[tuple[int, int]]:
    points: list[tuple[int, int]] = []
    for depth in range(1, 5):
        for offset in range(-4, -depth + 1):
            q = 4 + depth
            r = offset
            for _ in range(direction):
                q, r = -r, q + r
            points.append((q, r))
    return points


def ludo_track_cells() -> list[tuple[int, int]]:
    """Exact 52 outer cells (col, row) on a classic 15x15 Ludo cross board, starting at Red start (1, 6)."""
    cells: list[tuple[int, int]] = []
    # 0..4: right along top of left arm
    for c in range(1, 6):
        cells.append((c, 6))
    # 5..10: up along left of top arm
    for r in range(5, -1, -1):
        cells.append((6, r))
    # 11..12: top cap
    cells.append((7, 0))
    cells.append((8, 0))
    # 13..17: down along right of top arm (13 = Yellow start at (8, 1))
    for r in range(1, 6):
        cells.append((8, r))
    # 18..23: right along top of right arm
    for c in range(9, 15):
        cells.append((c, 6))
    # 24..25: right cap
    cells.append((14, 7))
    cells.append((14, 8))
    # 26..30: left along bottom of right arm (26 = Blue start at (13, 8))
    for c in range(13, 8, -1):
        cells.append((c, 8))
    # 31..36: down along right of bottom arm
    for r in range(9, 15):
        cells.append((8, r))
    # 37..38: bottom cap
    cells.append((7, 14))
    cells.append((6, 14))
    # 39..43: up along left of bottom arm (39 = Green start at (6, 13))
    for r in range(13, 8, -1):
        cells.append((6, r))
    # 44..49: left along bottom of left arm
    for c in range(5, -1, -1):
        cells.append((c, 8))
    # 50..51: left cap
    cells.append((0, 7))
    cells.append((0, 6))
    assert len(cells) == 52
    return cells


LUDO_TRACK = ludo_track_cells()


def draw_glyph(draw, text: str, cx: float, cy: float, scale: int, color: tuple[int, ...],
               shadow: tuple[int, ...] | None = None) -> None:
    """Crisp pixel-bitmap font renderer for 0-9, A-Z, and common punctuation so textures never depend on tiny fonts."""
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
        "M": ("10001", "11011", "10101", "10101", "10001", "10001", "10001"),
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
        "+": ("00000", "00100", "00100", "11111", "00100", "00100", "00000"),
        "-": ("00000", "00000", "00000", "11111", "00000", "00000", "00000"),
        "$": ("00100", "01111", "10100", "01110", "00101", "11110", "00100"),
        "!": ("00100", "00100", "00100", "00100", "00100", "00000", "00100"),
        "?": ("01110", "10001", "00010", "00100", "00100", "00000", "00100"),
        ":": ("00000", "00100", "00100", "00000", "00100", "00100", "00000"),
        "/": ("00001", "00010", "00100", "00100", "01000", "10000", "00000"),
        " ": ("00000", "00000", "00000", "00000", "00000", "00000", "00000"),
    }
    chars = [c for c in text.upper() if c in font5x7]
    if not chars:
        return
    total_w = len(chars) * 5 * scale + (len(chars) - 1) * scale
    total_h = 7 * scale
    start_x = int(round(cx - total_w / 2.0))
    start_y = int(round(cy - total_h / 2.0))
    for idx, ch in enumerate(chars):
        ox = start_x + idx * 6 * scale
        for r, row_bits in enumerate(font5x7[ch]):
            for c, bit in enumerate(row_bits):
                if bit == "1":
                    x0 = ox + c * scale
                    y0 = start_y + r * scale
                    if shadow is not None:
                        draw.rectangle((x0 + max(1, scale // 2), y0 + max(1, scale // 2),
                                        x0 + scale - 1 + max(1, scale // 2), y0 + scale - 1 + max(1, scale // 2)),
                                       fill=shadow)
                    draw.rectangle((x0, y0, x0 + scale - 1, y0 + scale - 1), fill=color)


def draw_suit(draw, suit: int, cx: int, cy: int, color: tuple[int, int, int], size: int) -> None:
    half = size // 2
    if suit == 0:  # heart
        r = max(2, half // 2 + 1)
        draw.ellipse((cx - half, cy - half, cx + 1, cy - half + 2 * r), fill=color)
        draw.ellipse((cx - 1, cy - half, cx + half, cy - half + 2 * r), fill=color)
        draw.polygon(((cx - half, cy - half + r), (cx + half, cy - half + r), (cx, cy + half + 2)), fill=color)
    elif suit == 1:  # diamond
        draw.polygon(((cx, cy - half - 2), (cx + half, cy), (cx, cy + half + 2), (cx - half, cy)), fill=color)
    elif suit == 2:  # club
        r = max(2, half // 2)
        draw.ellipse((cx - r, cy - half - 1, cx + r, cy - half - 1 + 2 * r), fill=color)
        draw.ellipse((cx - half, cy - r + 1, cx - half + 2 * r, cy + r + 1), fill=color)
        draw.ellipse((cx + half - 2 * r, cy - r + 1, cx + half, cy + r + 1), fill=color)
        draw.polygon(((cx - 2, cy), (cx + 2, cy), (cx + 4, cy + half + 2), (cx - 4, cy + half + 2)), fill=color)
    else:  # spade
        r = max(2, half // 2 + 1)
        draw.polygon(((cx, cy - half - 2), (cx + half, cy), (cx - half, cy)), fill=color)
        draw.ellipse((cx - half, cy - 2, cx, cy + r + 2), fill=color)
        draw.ellipse((cx, cy - 2, cx + half, cy + r + 2), fill=color)
        draw.polygon(((cx - 2, cy + 2), (cx + 2, cy + 2), (cx + 4, cy + half + 3), (cx - 4, cy + half + 3)), fill=color)


def draw_table_frame(draw, size: int, felt_fill: tuple[int, int, int]) -> None:
    """256x256 carved walnut frame with brass corner inlays and exact 16px (0.1875m) rim."""
    wood_mid = (88, 50, 29)
    wood_light = (118, 70, 39)
    wood_dark = (56, 31, 18)
    brass = (206, 168, 86)
    draw.rectangle((0, 0, size - 1, size - 1), fill=wood_mid)
    for step in range(0, size, 8):
        shade = wood_light if (step // 8) % 2 == 0 else wood_dark
        draw.line((0, step, size - 1, step), fill=shade, width=1)
    # Outer bevel & brass trim
    draw.rectangle((0, 0, size - 1, size - 1), outline=(42, 23, 13), width=2)
    draw.rectangle((4, 4, size - 5, size - 5), outline=brass, width=2)
    # Brass corner L-brackets
    for cx in (4, size - 18):
        for cy in (4, size - 18):
            draw.rectangle((cx, cy, cx + 13, cy + 3), fill=brass)
            draw.rectangle((cx, cy, cx + 3, cy + 13), fill=brass)
    # Inner shadow groove right at pixel 14..15, felt begins at pixel 16 (-1.3125m) to 239 (+1.3125m)
    draw.rectangle((13, 13, size - 14, size - 14), fill=(38, 21, 12))
    draw.rectangle((BORDER_PX, BORDER_PX, size - BORDER_PX - 1, size - BORDER_PX - 1), fill=felt_fill)


def png(path: Path, base: tuple[int, int, int], accent: tuple[int, int, int], mark: int,
        kind: str = "") -> None:
    """Generate crisp, aspect-ratio-true textures for GameCraft tables, chairs, cards, dice, and pieces."""
    from PIL import Image, ImageDraw

    path.parent.mkdir(parents=True, exist_ok=True)

    if kind == "table-wood":
        image = Image.new("RGBA", (64, 64), (82, 46, 25, 255))
        wood = ImageDraw.Draw(image)
        for y in range(64):
            shade = ((94, 54, 29), (82, 46, 25), (104, 62, 34), (70, 39, 21))[(y // 8) % 4]
            wood.line((0, y, 63, y), fill=shade)
        wood.rectangle((0, 0, 63, 3), fill=(52, 29, 16))
        wood.rectangle((0, 60, 63, 63), fill=(46, 25, 14))
        wood.line((0, 5, 63, 5), fill=(186, 148, 74), width=2)
        image.save(path)
        return

    if kind == "table-leg":
        image = Image.new("RGBA", (64, 64), (72, 40, 22, 255))
        wood = ImageDraw.Draw(image)
        for x in range(64):
            shade = ((84, 48, 26), (70, 39, 21), (92, 54, 30), (58, 32, 17))[(x // 8) % 4]
            wood.line((x, 0, x, 63), fill=shade)
        wood.rectangle((0, 0, 63, 5), fill=(48, 26, 14))
        wood.rectangle((0, 56, 63, 63), fill=(188, 152, 78))  # brass foot ferrule
        image.save(path)
        return

    if kind == "card-edge":
        image = Image.new("RGBA", (64, 64), (242, 238, 226, 255))
        draw = ImageDraw.Draw(image)
        for y in range(0, 64, 3):
            draw.line((0, y, 63, y), fill=(212, 206, 190), width=1)
        draw.rectangle((0, 0, 63, 3), fill=(250, 248, 240))
        draw.rectangle((0, 60, 63, 63), fill=(186, 180, 165))
        image.save(path)
        return

    if kind.startswith("table-"):
        game = kind[6:]
        size = TABLE_TEX
        image = Image.new("RGBA", (size, size), (86, 48, 28, 255))
        draw = ImageDraw.Draw(image)
        felts = {
            "chess": (36, 74, 52),
            "checkers": (58, 40, 28),
            "ludo": (236, 228, 206),
            "chinese-checkers": (28, 48, 74),
            "monopoly": (204, 224, 198),
            "uno": (26, 92, 50),
            "solitaire": (28, 96, 54),
            "sudoku": (232, 225, 206),
            "blackjack": (18, 92, 56),
            "generic": (32, 86, 54),
        }
        draw_table_frame(draw, size, felts.get(game, base))

        if game == "chess":
            # 8x8 board spans [-1.04m .. +1.04m], cell = 0.26m (leaves 27cm south apron for promotion tray)
            b0 = m_to_px(-1.04)
            b1 = m_to_px(1.04)
            draw.rectangle((b0 - 5, b0 - 5, b1 + 5, b1 + 5), fill=(48, 30, 19), outline=(198, 162, 84), width=2)
            for row in range(8):
                for col in range(8):
                    x0 = round(m_to_px(-1.04 + col * 0.26))
                    y0 = round(m_to_px(-1.04 + row * 0.26))
                    x1 = round(m_to_px(-1.04 + (col + 1) * 0.26))
                    y1 = round(m_to_px(-1.04 + (row + 1) * 0.26))
                    sq_color = (238, 228, 202) if (row + col) % 2 == 0 else (76, 124, 82)
                    draw.rectangle((x0, y0, x1 - 1, y1 - 1), fill=sq_color)
        elif game == "checkers":
            # 8x8 board spans [-1.12m .. +1.12m], cell = 0.28m
            b0 = m_to_px(-1.12)
            b1 = m_to_px(1.12)
            draw.rectangle((b0 - 5, b0 - 5, b1 + 5, b1 + 5), fill=(42, 25, 16), outline=(196, 154, 78), width=2)
            for row in range(8):
                for col in range(8):
                    x0 = round(m_to_px(-1.12 + col * 0.28))
                    y0 = round(m_to_px(-1.12 + row * 0.28))
                    x1 = round(m_to_px(-1.12 + (col + 1) * 0.28))
                    y1 = round(m_to_px(-1.12 + (row + 1) * 0.28))
                    # Playable dark squares at (file + rank) % 2 == 1 <=> (col + (7 - row)) % 2 == 1 <=> (row + col) % 2 == 0
                    sq_color = (84, 50, 32) if (row + col) % 2 == 0 else (218, 194, 152)
                    draw.rectangle((x0, y0, x1 - 1, y1 - 1), fill=sq_color)
        elif game == "ludo":
            # True 15x15 cross-shaped Ludo board spanning [-1.20m .. +1.20m], cell = 0.16m
            cell_m = 0.16
            start_m = -1.20
            b0 = round(m_to_px(-1.20))
            b1 = round(m_to_px(1.20))
            draw.rectangle((b0 - 2, b0 - 2, b1 + 2, b1 + 2), fill=(248, 244, 232), outline=(58, 44, 30), width=2)
            red, yellow, blue, green = (214, 54, 54), (238, 192, 42), (52, 114, 208), (54, 164, 82)
            # 1) Draw all 15x15 cells for the cross arms (cols 6..8 or rows 6..8)
            for r in range(15):
                for c in range(15):
                    if not (6 <= c <= 8 or 6 <= r <= 8):
                        continue
                    if 6 <= c <= 8 and 6 <= r <= 8:
                        continue
                    x0 = round(m_to_px(start_m + c * cell_m))
                    y0 = round(m_to_px(start_m + r * cell_m))
                    x1 = round(m_to_px(start_m + (c + 1) * cell_m))
                    y1 = round(m_to_px(start_m + (r + 1) * cell_m))
                    fill = (250, 247, 238)
                    # Colored home lanes & start squares
                    if r == 7 and 1 <= c <= 5:
                        fill = red
                    elif c == 7 and 1 <= r <= 5:
                        fill = yellow
                    elif r == 7 and 9 <= c <= 13:
                        fill = blue
                    elif c == 7 and 9 <= r <= 13:
                        fill = green
                    elif (c, r) == (1, 6):
                        fill = red
                    elif (c, r) == (8, 1):
                        fill = yellow
                    elif (c, r) == (13, 8):
                        fill = blue
                    elif (c, r) == (6, 13):
                        fill = green
                    elif (c, r) in ((6, 2), (12, 6), (8, 12), (2, 8)):
                        fill = (232, 214, 168)  # star safe squares
                    draw.rectangle((x0, y0, x1, y1), fill=fill, outline=(96, 84, 68), width=1)
            # 2) Four 6x6 corner yards with 2x2 white token pads
            yards = (
                (0, 0, red),
                (9, 0, yellow),
                (9, 9, blue),
                (0, 9, green),
            )
            for yc, yr, ycol in yards:
                yx0 = round(m_to_px(start_m + yc * cell_m))
                yy0 = round(m_to_px(start_m + yr * cell_m))
                yx1 = round(m_to_px(start_m + (yc + 6) * cell_m))
                yy1 = round(m_to_px(start_m + (yr + 6) * cell_m))
                draw.rectangle((yx0, yy0, yx1, yy1), fill=ycol, outline=(58, 44, 30), width=2)
                ix0 = round(m_to_px(start_m + (yc + 1.0) * cell_m))
                iy0 = round(m_to_px(start_m + (yr + 1.0) * cell_m))
                ix1 = round(m_to_px(start_m + (yc + 5.0) * cell_m))
                iy1 = round(m_to_px(start_m + (yr + 5.0) * cell_m))
                draw.rounded_rectangle((ix0, iy0, ix1, iy1), radius=6, fill=(248, 244, 232), outline=(58, 44, 30), width=2)
                for tc, tr in ((1.9, 1.9), (4.1, 1.9), (1.9, 4.1), (4.1, 4.1)):
                    px = m_to_px(start_m + (yc + tc) * cell_m)
                    py = m_to_px(start_m + (yr + tr) * cell_m)
                    draw.ellipse((px - 7, py - 7, px + 7, py + 7), fill=ycol, outline=(58, 44, 30), width=2)
            # 3) Center 3x3 home triangles (cols 6..9, rows 6..9)
            cx0, cy0 = round(m_to_px(start_m + 6 * cell_m)), round(m_to_px(start_m + 6 * cell_m))
            cx1, cy1 = round(m_to_px(start_m + 9 * cell_m)), round(m_to_px(start_m + 9 * cell_m))
            mid = round(m_to_px(0.0))
            draw.polygon(((cx0, cy0), (mid, mid), (cx0, cy1)), fill=red, outline=(58, 44, 30))
            draw.polygon(((cx0, cy0), (cx1, cy0), (mid, mid)), fill=yellow, outline=(58, 44, 30))
            draw.polygon(((cx1, cy0), (cx1, cy1), (mid, mid)), fill=blue, outline=(58, 44, 30))
            draw.polygon(((cx0, cy1), (cx1, cy1), (mid, mid)), fill=green, outline=(58, 44, 30))
            draw.ellipse((mid - 11, mid - 11, mid + 11, mid + 11), fill=(250, 246, 234), outline=(58, 44, 30), width=2)
        elif game == "chinese-checkers":
            # 121-hole star using exact HEX_SPACING = 0.095m (max tip Z = +-1.14m inside +-1.3125m)
            draw.ellipse((22, 22, size - 23, size - 23), fill=(36, 62, 94), outline=(206, 172, 92), width=3)
            arm_colors = (
                (214, 58, 58), (238, 194, 48), (62, 122, 214),
                (58, 168, 94), (168, 82, 192), (238, 136, 48),
            )
            hole_colors: dict[tuple[int, int], tuple[int, int, int]] = {}
            for q in range(-4, 5):
                for r in range(-4, 5):
                    if max(abs(q), abs(r), abs(q + r)) <= 4:
                        hole_colors[(q, r)] = (228, 214, 178)
            for direction in range(6):
                for pos in draw_star_arm(direction):
                    hole_colors[pos] = arm_colors[direction]
            # Draw subtle lattice lines between adjacent holes
            dirs = ((1, 0), (0, 1), (-1, 1))
            for (q, r) in hole_colors:
                x0 = m_to_px(HEX_SPACING * (math.sqrt(3.0) * q + math.sqrt(3.0) / 2.0 * r))
                y0 = m_to_px(HEX_SPACING * 1.5 * r)
                for dq, dr in dirs:
                    nb = (q + dq, r + dr)
                    if nb in hole_colors:
                        x1 = m_to_px(HEX_SPACING * (math.sqrt(3.0) * nb[0] + math.sqrt(3.0) / 2.0 * nb[1]))
                        y1 = m_to_px(HEX_SPACING * 1.5 * nb[1])
                        draw.line((x0, y0, x1, y1), fill=(72, 98, 132), width=1)
            for (q, r), color in hole_colors.items():
                px = m_to_px(HEX_SPACING * (math.sqrt(3.0) * q + math.sqrt(3.0) / 2.0 * r))
                py = m_to_px(HEX_SPACING * 1.5 * r)
                draw.ellipse((px - 5, py - 5, px + 5, py + 5), fill=color, outline=(18, 28, 44), width=2)
        elif game == "monopoly":
            # Exact outer = 1.24m, inner = 0.88m, 9 property spaces between -0.88m and +0.88m
            outer = m_to_px(1.24)
            outer_min = m_to_px(-1.24)
            inner = m_to_px(0.88)
            inner_min = m_to_px(-0.88)
            draw.rectangle((outer_min, outer_min, outer, outer), fill=(232, 239, 224), outline=(44, 58, 46), width=2)
            draw.rectangle((inner_min, inner_min, inner, inner), fill=(198, 222, 192), outline=(58, 78, 60), width=2)
            # 4 corners: GO (BR), Jail (BL), Free Parking (TL), Go To Jail (TR)
            draw.rectangle((inner, inner, outer, outer), fill=(242, 230, 184), outline=(44, 58, 46), width=2)
            draw.rectangle((outer_min, inner, inner_min, outer), fill=(236, 186, 112), outline=(44, 58, 46), width=2)
            draw.rectangle((outer_min, outer_min, inner_min, inner_min), fill=(214, 228, 240), outline=(44, 58, 46), width=2)
            draw.rectangle((inner, outer_min, outer, inner_min), fill=(228, 132, 124), outline=(44, 58, 46), width=2)
            step_m = 1.76 / 9.0
            bottom_colors = [(142, 86, 48), None, (142, 86, 48), None, (52, 52, 58), (126, 192, 236), None, (126, 192, 236), (126, 192, 236)]
            left_colors = [(198, 66, 142), None, (198, 66, 142), (198, 66, 142), (52, 52, 58), (236, 140, 42), None, (236, 140, 42), (236, 140, 42)]
            top_colors = [(214, 48, 48), None, (214, 48, 48), (214, 48, 48), (52, 52, 58), (238, 206, 52), (238, 206, 52), None, (238, 206, 52)]
            right_colors = [(48, 156, 82), (48, 156, 82), None, (48, 156, 82), (52, 52, 58), None, (44, 88, 188), None, (44, 88, 188)]
            band = 8
            for i in range(9):
                # Bottom: pos 1..9 goes +0.88 down to -0.88 in X
                bx0 = round(m_to_px(0.88 - (i + 1) * step_m))
                bx1 = round(m_to_px(0.88 - i * step_m))
                draw.rectangle((bx0, round(inner), bx1, round(outer)), outline=(68, 82, 70), width=1)
                if bottom_colors[i]:
                    draw.rectangle((bx0 + 1, round(inner) + 1, bx1 - 1, round(inner) + band), fill=bottom_colors[i])
                # Left: pos 11..19 goes +0.88 down to -0.88 in Z
                ly0 = round(m_to_px(0.88 - (i + 1) * step_m))
                ly1 = round(m_to_px(0.88 - i * step_m))
                draw.rectangle((round(outer_min), ly0, round(inner_min), ly1), outline=(68, 82, 70), width=1)
                if left_colors[i]:
                    draw.rectangle((round(inner_min) - band, ly0 + 1, round(inner_min) - 1, ly1 - 1), fill=left_colors[i])
                # Top: pos 21..29 goes -0.88 up to +0.88 in X
                tx0 = round(m_to_px(-0.88 + i * step_m))
                tx1 = round(m_to_px(-0.88 + (i + 1) * step_m))
                draw.rectangle((tx0, round(outer_min), tx1, round(inner_min)), outline=(68, 82, 70), width=1)
                if top_colors[i]:
                    draw.rectangle((tx0 + 1, round(inner_min) - band, tx1 - 1, round(inner_min) - 1), fill=top_colors[i])
                # Right: pos 31..39 goes -0.88 up to +0.88 in Z
                ry0 = round(m_to_px(-0.88 + i * step_m))
                ry1 = round(m_to_px(-0.88 + (i + 1) * step_m))
                draw.rectangle((round(inner), ry0, round(outer), ry1), outline=(68, 82, 70), width=1)
                if right_colors[i]:
                    draw.rectangle((round(inner) + 1, ry0 + 1, round(inner) + band, ry1 - 1), fill=right_colors[i])
            # Center banner
            draw.rounded_rectangle((round(m_to_px(-0.42)), round(m_to_px(-0.18)),
                                    round(m_to_px(0.42)), round(m_to_px(0.18))),
                                   radius=8, fill=(192, 46, 44), outline=(248, 240, 214), width=2)
            draw_glyph(draw, "GC", 128, 128, 2, (250, 244, 224))
        elif game == "sudoku":
            # 9x9 grid X in [-0.99..+0.99], Z in [-1.16..+0.82], cell = 0.22m; digit tray at Z=+1.05m
            gx0, gx1 = round(m_to_px(-0.99)), round(m_to_px(0.99))
            gz0, gz1 = round(m_to_px(-1.16)), round(m_to_px(0.82))
            draw.rectangle((gx0 - 3, gz0 - 3, gx1 + 3, gz1 + 3), fill=(249, 246, 236), outline=(38, 54, 44), width=3)
            for r in range(9):
                for c in range(9):
                    if ((r // 3) + (c // 3)) % 2 == 1:
                        cx0 = round(m_to_px(-0.99 + c * 0.22))
                        cz0 = round(m_to_px(-1.16 + r * 0.22))
                        cx1 = round(m_to_px(-0.99 + (c + 1) * 0.22))
                        cz1 = round(m_to_px(-1.16 + (r + 1) * 0.22))
                        draw.rectangle((cx0, cz0, cx1, cz1), fill=(238, 234, 218))
            for i in range(10):
                px = round(m_to_px(-0.99 + i * 0.22))
                pz = round(m_to_px(-1.16 + i * 0.22))
                w = 3 if i % 3 == 0 else 1
                col_line = (38, 54, 44) if i % 3 == 0 else (142, 152, 138)
                draw.line((px, gz0, px, gz1), fill=col_line, width=w)
                draw.line((gx0, pz, gx1, pz), fill=col_line, width=w)
            # South digit input tray bar centered at Z = +1.05m ([-0.99..+0.99] x [+0.93..+1.17])
            draw.rounded_rectangle((gx0, round(m_to_px(0.92)), gx1, round(m_to_px(1.18))),
                                   radius=6, fill=(214, 206, 184), outline=(74, 88, 72), width=2)
        elif game == "uno":
            # 3x3 casino felt with inlaid gold ring, exact Draw (-0.32, -0.22) and Discard (+0.32, -0.22) slots
            draw.ellipse((round(m_to_px(-1.14)), round(m_to_px(-1.14)),
                          round(m_to_px(1.14)), round(m_to_px(1.14))),
                         outline=(198, 166, 88), width=3)
            for sx in (-0.32, 0.32):
                x0 = round(m_to_px(sx - 0.14))
                x1 = round(m_to_px(sx + 0.14))
                z0 = round(m_to_px(-0.22 - 0.19))
                z1 = round(m_to_px(-0.22 + 0.19))
                draw.rounded_rectangle((x0, z0, x1, z1), radius=5, fill=(22, 78, 42), outline=(218, 194, 124), width=2)
            # Player hand arc tray guide along Z = +0.78m
            draw.rounded_rectangle((round(m_to_px(-1.08)), round(m_to_px(0.58)),
                                    round(m_to_px(1.08)), round(m_to_px(1.02))),
                                   radius=10, fill=(22, 80, 44), outline=(72, 138, 86), width=2)
        elif game == "solitaire":
            # 7 columns at x = (col - 3) * 0.34m; top row at z = -0.96m (cols 0, 1, and 3..6), tableau z = [-0.44..+1.12m]
            for col in (0, 1, 3, 4, 5, 6):
                cx = (col - 3) * 0.34
                draw.rounded_rectangle((round(m_to_px(cx - 0.13)), round(m_to_px(-0.96 - 0.18)),
                                        round(m_to_px(cx + 0.13)), round(m_to_px(-0.96 + 0.18))),
                                       radius=4, fill=(22, 80, 44), outline=(146, 192, 136), width=2)
            for col in range(7):
                cx = (col - 3) * 0.34
                draw.rounded_rectangle((round(m_to_px(cx - 0.13)), round(m_to_px(-0.62)),
                                        round(m_to_px(cx + 0.13)), round(m_to_px(1.18))),
                                       radius=4, outline=(58, 124, 72), width=1)
        elif game == "blackjack":
            # Casino felt with gold semicircular dealer arc, dealer zone, and 6 betting circles inside +-1.3125m
            draw.arc((round(m_to_px(-1.18)), round(m_to_px(-1.55)),
                      round(m_to_px(1.18)), round(m_to_px(0.55))),
                     start=15, end=165, fill=(218, 182, 86), width=3)
            draw.arc((round(m_to_px(-1.02)), round(m_to_px(-1.38)),
                      round(m_to_px(1.02)), round(m_to_px(0.38))),
                     start=20, end=160, fill=(176, 148, 72), width=2)
            # Dealer card zone at z = -0.82m
            draw.rounded_rectangle((round(m_to_px(-0.56)), round(m_to_px(-1.05)),
                                    round(m_to_px(0.56)), round(m_to_px(-0.58))),
                                   radius=6, fill=(14, 74, 44), outline=(218, 182, 86), width=2)
            # Subtle banner text
            draw_glyph(draw, "BLACKJACK 3:2", 128, round(m_to_px(-0.22)), 1, (226, 198, 108))
            # Player card tray & betting circles along z = +0.34m..+0.92m
            for idx in range(5):
                bx = (idx - 2) * 0.44
                px = round(m_to_px(bx))
                py = round(m_to_px(0.28))
                draw.ellipse((px - 10, py - 10, px + 10, py + 10), fill=(14, 74, 44), outline=(218, 182, 86), width=2)
            draw.rounded_rectangle((round(m_to_px(-1.10)), round(m_to_px(0.54)),
                                    round(m_to_px(1.10)), round(m_to_px(1.12))),
                                   radius=10, fill=(14, 74, 44), outline=(88, 152, 104), width=2)
        elif game == "generic":
            # Neutral luxury felt table with gold border for 3rd-party GameCraft modules
            draw.rounded_rectangle((round(m_to_px(-1.14)), round(m_to_px(-1.14)),
                                    round(m_to_px(1.14)), round(m_to_px(1.14))),
                                   radius=12, fill=(26, 74, 46), outline=(206, 172, 92), width=2)
            draw.ellipse((round(m_to_px(-0.42)), round(m_to_px(-0.42)),
                          round(m_to_px(0.42)), round(m_to_px(0.42))),
                         outline=(198, 166, 88), width=2)
            draw_glyph(draw, "GC", 128, 128, 3, (226, 196, 104))

        image.save(path)
        return

    # Cards use proportional 90x126 (5:7 = 10:14) drawing resampled into 128x128 square atlas PNG!
    if kind.startswith("uno-card-") or kind == "uno-draw-pile":
        cw, ch = 90, 126
        canvas = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
        cdraw = ImageDraw.Draw(canvas)
        cdraw.rounded_rectangle((2, 2, cw - 3, ch - 3), radius=12, fill=(18, 18, 20))
        cdraw.rounded_rectangle((6, 6, cw - 7, ch - 7), radius=10, fill=(250, 246, 234))
        colors = ((214, 44, 48), (236, 188, 34), (46, 156, 74), (46, 106, 208))
        if kind == "uno-draw-pile":
            cdraw.rounded_rectangle((11, 11, cw - 12, ch - 12), radius=8, fill=(28, 28, 32))
            cdraw.ellipse((16, 28, cw - 17, ch - 29), fill=(214, 44, 48), outline=(250, 246, 234), width=3)
            draw_glyph(cdraw, "UNO", cw / 2, ch / 2, 4, (252, 224, 68), shadow=(20, 20, 24))
        else:
            card = int(kind.rsplit("-", 1)[1])
            if card < 52:
                card_color = colors[card // 13]
                rank = card % 13
                symbol = str(rank) if rank < 10 else ("S" if rank == 10 else "R" if rank == 11 else "+2")
                cdraw.rounded_rectangle((11, 11, cw - 12, ch - 12), radius=8, fill=card_color)
                cdraw.ellipse((17, 30, cw - 18, ch - 31), fill=(250, 246, 234))
                cdraw.ellipse((22, 36, cw - 23, ch - 37), fill=card_color)
                draw_glyph(cdraw, symbol, cw / 2, ch / 2, 4 if len(symbol) == 1 else 3,
                           (252, 250, 242), shadow=(24, 24, 28))
                draw_glyph(cdraw, symbol, 21, 22, 2, (252, 250, 242), shadow=(24, 24, 28))
                draw_glyph(cdraw, symbol, cw - 21, ch - 22, 2, (252, 250, 242), shadow=(24, 24, 28))
            else:
                rank = card - 52
                symbol = "W" if rank == 0 else "+4"
                cdraw.rounded_rectangle((11, 11, cw - 12, ch - 12), radius=8, fill=(30, 30, 36))
                for idx, col_rgb in enumerate(colors):
                    cdraw.pieslice((18, 30, cw - 19, ch - 31), start=idx * 90, end=(idx + 1) * 90, fill=col_rgb)
                cdraw.ellipse((18, 30, cw - 19, ch - 31), outline=(250, 246, 234), width=3)
                draw_glyph(cdraw, symbol, cw / 2, ch / 2, 4 if len(symbol) == 1 else 3,
                           (255, 252, 240), shadow=(18, 18, 22))
                draw_glyph(cdraw, symbol, 22, 22, 2, (255, 252, 240))
        canvas.resize((128, 128), Image.Resampling.NEAREST).save(path)
        return

    if kind.startswith("solitaire-card-") or kind == "solitaire-deck" or kind == "solitaire-slot":
        cw, ch = 90, 126
        canvas = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
        cdraw = ImageDraw.Draw(canvas)
        if kind == "solitaire-slot":
            cdraw.rounded_rectangle((4, 4, cw - 5, ch - 5), radius=10, fill=(24, 82, 46, 180),
                                    outline=(168, 214, 158, 235), width=4)
            cdraw.ellipse((26, 44, cw - 27, ch - 45), outline=(168, 214, 158, 210), width=3)
        elif kind == "solitaire-deck":
            cdraw.rounded_rectangle((2, 2, cw - 3, ch - 3), radius=10, fill=(22, 24, 30))
            cdraw.rounded_rectangle((6, 6, cw - 7, ch - 7), radius=8, fill=(248, 244, 232))
            cdraw.rounded_rectangle((11, 11, cw - 12, ch - 12), radius=6, fill=(36, 78, 148),
                                    outline=(212, 178, 96), width=3)
            for step in range(18, cw - 18, 10):
                cdraw.line((step, 16, step, ch - 17), fill=(52, 98, 172), width=2)
            for step in range(20, ch - 20, 10):
                cdraw.line((16, step, cw - 17, step), fill=(52, 98, 172), width=2)
            cdraw.ellipse((26, 44, cw - 27, ch - 45), fill=(248, 244, 232), outline=(212, 178, 96), width=2)
            draw_glyph(cdraw, "GC", cw / 2, ch / 2, 2, (36, 78, 148))
        else:
            card = int(kind.rsplit("-", 1)[1])
            suit = card // 13
            rank = card % 13
            rank_text = ("A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K")[rank]
            ink = (198, 36, 46) if suit < 2 else (26, 30, 36)
            cdraw.rounded_rectangle((2, 2, cw - 3, ch - 3), radius=10, fill=(26, 26, 30))
            cdraw.rounded_rectangle((5, 5, cw - 6, ch - 6), radius=8, fill=(252, 250, 240))
            cdraw.rounded_rectangle((8, 8, cw - 9, ch - 9), radius=6, outline=(224, 218, 202), width=1)
            draw_glyph(cdraw, rank_text, 19 if len(rank_text) == 1 else 22, 20, 2, ink)
            draw_suit(cdraw, suit, 19, 38, ink, 14)
            draw_suit(cdraw, suit, cw // 2, ch // 2 + 4, ink, 28)
            draw_glyph(cdraw, rank_text, cw - (19 if len(rank_text) == 1 else 22), ch - 20, 2, ink)
        canvas.resize((128, 128), Image.Resampling.NEAREST).save(path)
        return

    image = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)

    if kind == "chess-move-marker":
        draw.ellipse((4, 4, 59, 59), fill=(62, 216, 98, 225), outline=(236, 255, 238, 255), width=4)
        draw.ellipse((18, 18, 45, 45), fill=(32, 152, 66, 235))
        image.save(path)
        return

    if kind == "chess-selected-marker":
        draw.rounded_rectangle((2, 2, 61, 61), radius=10, fill=(252, 198, 44, 90),
                               outline=(255, 226, 92, 255), width=6)
        draw.rounded_rectangle((8, 8, 55, 55), radius=7, outline=(168, 108, 14, 240), width=2)
        image.save(path)
        return

    if kind.startswith("uno-wild-"):
        wmap = {
            "uno-wild-red": (214, 44, 48),
            "uno-wild-yellow": (236, 188, 34),
            "uno-wild-green": (46, 156, 74),
            "uno-wild-blue": (46, 106, 208),
        }
        col = wmap[kind]
        draw.ellipse((3, 3, 60, 60), fill=(24, 24, 28, 255), outline=(250, 246, 232, 255), width=3)
        draw.ellipse((9, 9, 54, 54), fill=col + (255,), outline=(255, 255, 245, 255), width=2)
        draw_glyph(draw, kind.rsplit("-", 1)[1][0].upper(), 32, 32, 3, (255, 255, 245))
        image.save(path)
        return

    if kind in ("uno-call", "uno-pass", "action-buy", "action-skip", "action-end", "action-cancel",
                "action-hit", "action-stand", "action-double", "action-split", "action-deal",
                "action-insurance", "action-surrender"):
        specs = {
            "uno-call": ((208, 42, 46), "UNO"),
            "uno-pass": ((48, 148, 76), "PASS"),
            "action-buy": ((42, 156, 82), "BUY"),
            "action-skip": ((204, 118, 38), "SKIP"),
            "action-end": ((54, 112, 196), "END"),
            "action-cancel": ((186, 52, 52), "BACK"),
            "action-hit": ((40, 162, 82), "HIT"),
            "action-stand": ((196, 48, 52), "STAY"),
            "action-double": ((214, 156, 30), "2X"),
            "action-split": ((48, 112, 206), "SPLT"),
            "action-deal": ((36, 148, 78), "DEAL"),
            "action-insurance": ((188, 126, 34), "INS"),
            "action-surrender": ((92, 102, 118), "FOLD"),
        }
        fill_rgb, label = specs[kind]
        draw.rounded_rectangle((2, 6, 61, 57), radius=14, fill=(24, 24, 28, 255),
                               outline=(246, 236, 206, 255), width=3)
        draw.rounded_rectangle((7, 11, 56, 52), radius=10, fill=fill_rgb + (255,))
        draw_glyph(draw, label, 32, 32, 2, (255, 250, 238), shadow=(22, 22, 26))
        image.save(path)
        return

    if kind.startswith("blackjack-chip-"):
        chip_specs = {
            "blackjack-chip-10": ((44, 112, 208), "10"),
            "blackjack-chip-25": ((42, 156, 82), "25"),
            "blackjack-chip-50": ((204, 46, 50), "50"),
            "blackjack-chip-100": ((36, 40, 48), "100"),
            "blackjack-chip-250": ((148, 58, 186), "250"),
        }
        chip_rgb, chip_label = chip_specs[kind]
        draw.ellipse((2, 2, 61, 61), fill=chip_rgb + (255,), outline=(24, 24, 28, 255), width=3)
        # White edge dashes
        for ang in range(0, 360, 45):
            rad = math.radians(ang)
            ex = round(32 + math.cos(rad) * 25)
            ey = round(32 + math.sin(rad) * 25)
            draw.ellipse((ex - 4, ey - 4, ex + 4, ey + 4), fill=(250, 246, 234, 255))
        draw.ellipse((12, 12, 51, 51), fill=(248, 244, 232, 255), outline=(218, 182, 86, 255), width=3)
        draw_glyph(draw, chip_label, 32, 32, 2 if len(chip_label) <= 2 else 1, chip_rgb, shadow=(22, 22, 26))
        image.save(path)
        return

    if kind == "blackjack-shoe":
        draw.rounded_rectangle((4, 8, 59, 55), radius=6, fill=(78, 44, 24, 255), outline=(212, 178, 96, 255), width=3)
        draw.rectangle((10, 14, 53, 49), fill=(36, 78, 148, 255), outline=(248, 244, 232, 255), width=2)
        draw_glyph(draw, "21", 32, 32, 3, (250, 224, 92), shadow=(20, 24, 34))
        image.save(path)
        return

    if kind == "dice" or kind.startswith("dice-"):
        face_val = 5 if kind == "dice" else int(kind.split("-")[1])
        draw.rounded_rectangle((2, 2, 61, 61), radius=10, fill=(248, 245, 236, 255),
                               outline=(48, 42, 38, 255), width=3)
        pip_layouts = {
            1: ((32, 32),),
            2: ((18, 18), (46, 46)),
            3: ((18, 18), (32, 32), (46, 46)),
            4: ((18, 18), (46, 18), (18, 46), (46, 46)),
            5: ((18, 18), (46, 18), (32, 32), (18, 46), (46, 46)),
            6: ((18, 16), (46, 16), (18, 32), (46, 32), (18, 48), (46, 48)),
        }
        pip_color = (196, 38, 42, 255) if face_val == 1 else (30, 28, 30, 255)
        r = 6 if face_val == 1 else 5
        for px, py in pip_layouts[face_val]:
            draw.ellipse((px - r, py - r, px + r, py + r), fill=pip_color)
        image.save(path)
        return

    if kind.startswith("sudoku-"):
        is_clue = kind.startswith("sudoku-clue-")
        digit = int(kind.rsplit("-", 1)[1])
        bg = (228, 222, 206, 255) if is_clue else (246, 252, 244, 255)
        border = (52, 60, 68, 255) if is_clue else (46, 142, 82, 255)
        fg = (28, 34, 42, 255) if is_clue else (24, 112, 62, 255)
        image = Image.new("RGBA", (64, 64), bg)
        draw = ImageDraw.Draw(image)
        draw.rounded_rectangle((2, 2, 61, 61), radius=6, fill=bg, outline=border, width=4)
        draw.rectangle((7, 7, 56, 56), outline=(176, 164, 134, 255) if is_clue else (142, 206, 162, 255), width=1)
        draw_glyph(draw, str(digit), 32, 32, 5, fg)
        image.save(path)
        return

    if kind.startswith("checkers-"):
        is_red = "red" in kind
        is_king = kind.endswith("king")
        main = (196, 44, 46, 255) if is_red else (42, 44, 52, 255)
        rim = (242, 138, 122, 255) if is_red else (118, 122, 136, 255)
        image = Image.new("RGBA", (64, 64), main)
        draw = ImageDraw.Draw(image)
        draw.ellipse((4, 4, 59, 59), fill=main, outline=rim, width=4)
        draw.ellipse((12, 12, 51, 51), outline=rim, width=2)
        if is_king:
            gold = (248, 206, 68, 255)
            draw.polygon(((18, 42), (16, 24), (25, 31), (32, 20), (39, 31), (48, 24), (46, 42)), fill=gold)
            draw.rectangle((18, 42, 46, 46), fill=gold)
        image.save(path)
        return

    if kind.startswith("chair-"):
        image = Image.new("RGBA", (64, 64), base + (255,))
        draw = ImageDraw.Draw(image)
        draw.rectangle((0, 0, 63, 63), fill=base + (255,), outline=(48, 30, 18, 255), width=4)
        draw.rectangle((6, 6, 57, 57), outline=accent + (255,), width=3)
        for gx in (18, 32, 46):
            for gy in (18, 32, 46):
                draw.ellipse((gx - 2, gy - 2, gx + 2, gy + 2), fill=accent + (255,))
        image.save(path)
        return

    # Rich glossy ceramic/acrylic finish for Ludo, Chinese Checkers, Monopoly tokens/houses, and controls
    image = Image.new("RGBA", (64, 64), base + (255,))
    draw = ImageDraw.Draw(image)
    draw.rectangle((0, 0, 63, 63), fill=base + (255,))
    draw.rectangle((3, 3, 60, 60), outline=(28, 26, 26, 255), width=3)
    draw.rectangle((8, 8, 55, 55), outline=accent + (255,), width=2)
    draw.ellipse((16, 14, 34, 28), fill=accent + (180,))
    image.save(path)


def box(x1: float, y1: float, z1: float, x2: float, y2: float, z2: float,
        tex: str = "#piece", full_up_uv: bool = False, side_tex: str | None = None) -> dict:
    s_tex = side_tex or tex
    faces = {
        direction: {"texture": s_tex, "uv": [0, 0, 16, 16]}
        for direction in ("north", "south", "east", "west", "down")
    }
    faces["up"] = {"texture": tex, "uv": [0, 0, 16, 16] if full_up_uv else [x1, z1, x2, z2]}
    return {"from": [x1, y1, z1], "to": [x2, y2, z2], "faces": faces}


def geometry(kind: str) -> list[dict]:
    if kind == "table-leg":
        return [box(3, 0, 3, 13, 16, 13, full_up_uv=True)]
    if kind.startswith("table-") and kind not in ("table-wood", "table-leg"):
        return [box(0, 0, 0, 16, 8, 16, tex="#board", full_up_uv=True, side_tex="#side")]
    if kind.startswith("chair-"):
        # Upholstered cushion + backrest + 4 carved wood legs (faces -Z when yaw=0 so player sits facing forward)
        return [
            box(2, 7.5, 2, 14, 10.5, 14, tex="#piece", full_up_uv=True, side_tex="#wood"),
            box(2.5, 10.5, 11.5, 13.5, 16, 14, tex="#piece", full_up_uv=True, side_tex="#piece"),
            box(2.5, 0, 2.5, 4.8, 7.5, 4.8, tex="#wood", full_up_uv=True),
            box(11.2, 0, 2.5, 13.5, 7.5, 4.8, tex="#wood", full_up_uv=True),
            box(2.5, 0, 11.2, 4.8, 7.5, 13.5, tex="#wood", full_up_uv=True),
            box(11.2, 0, 11.2, 13.5, 7.5, 13.5, tex="#wood", full_up_uv=True),
        ]
    # Portrait 10x14 (2.5:3.5) cards and matching portrait 10x14 tall decks!
    if kind.startswith("uno-card-") or kind.startswith("solitaire-card-"):
        return [box(3, 0, 1, 13, 0.7, 15, full_up_uv=True, side_tex="#edge")]
    if kind in ("uno-draw-pile", "solitaire-deck"):
        return [box(3, 0, 1, 13, 3.8, 15, full_up_uv=True, side_tex="#edge")]
    if kind == "solitaire-slot":
        return [box(3, 0, 1, 13, 0.35, 15, full_up_uv=True)]
    if kind in ("uno-call", "uno-pass", "action-buy", "action-skip", "action-end", "action-cancel",
                "action-hit", "action-stand", "action-double", "action-split", "action-deal",
                "action-insurance", "action-surrender"):
        return [box(1.5, 0, 2.5, 14.5, 1.8, 13.5, full_up_uv=True)]
    if kind.startswith("blackjack-chip-"):
        return [box(2.5, 0, 2.5, 13.5, 2.2, 13.5, full_up_uv=True)]
    if kind == "blackjack-shoe":
        return [box(2.0, 0, 1.0, 14.0, 6.5, 15.0, full_up_uv=True)]
    if kind == "roulette-wheel":
        return [box(0, 0, 0, 16, 1.6, 16, full_up_uv=True, side_tex="#wood")]
    if kind == "roulette-ball":
        return [box(2, 1, 2, 14, 13, 14, full_up_uv=True)]
    if kind.startswith("uno-wild-"):
        return [box(2, 0, 2, 14, 1.8, 14, full_up_uv=True)]
    if kind == "chess-move-marker":
        return [box(2, 0, 2, 14, 0.7, 14, full_up_uv=True)]
    if kind == "chess-selected-marker":
        return [box(0.5, 0, 0.5, 15.5, 0.8, 15.5, full_up_uv=True)]
    if kind.startswith("checkers-"):
        if kind.endswith("king"):
            return [
                box(1.5, 0, 1.5, 14.5, 3.2, 14.5, full_up_uv=True),
                box(2.0, 3.2, 2.0, 14.0, 6.2, 14.0, full_up_uv=True),
            ]
        return [box(1.5, 0, 1.5, 14.5, 3.4, 14.5, full_up_uv=True)]
    if kind.startswith("ludo-"):
        return [
            box(3.5, 0, 3.5, 12.5, 2.5, 12.5, full_up_uv=True),
            box(5.0, 2.5, 5.0, 11.0, 10.0, 11.0, full_up_uv=True),
            box(5.5, 10.0, 5.5, 10.5, 14.5, 10.5, full_up_uv=True),
        ]
    if kind.startswith("chinese-"):
        return [
            box(4.0, 0, 4.0, 12.0, 2.5, 12.0, full_up_uv=True),
            box(4.5, 2.5, 4.5, 11.5, 9.5, 11.5, full_up_uv=True),
            box(5.5, 9.5, 5.5, 10.5, 13.5, 10.5, full_up_uv=True),
        ]
    if kind == "monopoly-house":
        return [
            box(2, 0, 3, 14, 8, 13, full_up_uv=True),
            box(1, 8, 2, 15, 12, 14, full_up_uv=True),
            box(3.5, 12, 2.5, 12.5, 15, 13.5, full_up_uv=True),
        ]
    if kind == "monopoly-hotel":
        return [box(1.5, 0, 2, 14.5, 14, 14, full_up_uv=True), box(3, 14, 1.5, 13, 16, 14.5, full_up_uv=True)]
    if kind.startswith("monopoly-token-"):
        return [
            box(3.5, 0, 3.5, 12.5, 2.5, 12.5, full_up_uv=True),
            box(5.0, 2.5, 5.0, 11.0, 9.5, 11.0, full_up_uv=True),
            box(6.0, 9.5, 6.0, 10.0, 13.5, 10.0, full_up_uv=True),
        ]
    if kind.startswith("sudoku-"):
        return [box(1, 0, 1, 15, 2.4, 15, full_up_uv=True)]
    if kind == "dice" or kind.startswith("dice-"):
        return [box(1, 0, 1, 15, 14, 15, full_up_uv=True)]
    return [box(2, 0, 2, 14, 4, 14, full_up_uv=True), box(4, 4, 4, 12, 12, 12, full_up_uv=True)]


def palette(index: int) -> tuple[tuple[int, int, int], tuple[int, int, int]]:
    colors = [
        ((235, 226, 205), (176, 139, 80)), ((55, 48, 45), (133, 116, 91)),
        ((188, 52, 53), (249, 176, 138)), ((45, 48, 57), (145, 145, 157)),
        ((205, 42, 51), (255, 166, 80)), ((247, 202, 57), (255, 247, 154)),
        ((56, 111, 196), (147, 208, 247)), ((54, 151, 88), (171, 226, 127)),
        ((234, 132, 46), (255, 214, 148)), ((163, 74, 179), (234, 174, 226)),
        ((244, 244, 236), (221, 60, 56)), ((62, 123, 80), (143, 203, 123)),
    ]
    if 201 <= index <= 204:
        return colors[2] if index in (201, 202) else colors[3]
    if 301 <= index <= 304:
        return colors[(4, 5, 6, 7)[index - 301]]
    if 401 <= index <= 406:
        return colors[(4, 5, 6, 7, 9, 8)[index - 401]]
    if index == 501:
        return ((48, 158, 76), (168, 236, 178))
    if index == 505:
        return ((204, 44, 48), (252, 178, 168))
    if 506 <= index <= 511:
        return colors[(4, 5, 6, 7, 9, 10)[index - 506]]
    if 920 <= index <= 929:
        chair_palettes = [
            ((64, 116, 78), (218, 196, 136)),   # chess
            ((196, 56, 54), (246, 212, 112)),   # ludo
            ((48, 78, 122), (224, 188, 102)),   # chinese-checkers
            ((138, 52, 44), (224, 192, 138)),   # checkers
            ((46, 128, 76), (236, 214, 136)),   # monopoly
            ((188, 44, 48), (248, 208, 64)),    # uno
            ((42, 118, 68), (206, 228, 176)),   # solitaire
            ((74, 96, 82), (232, 218, 176)),    # sudoku
            ((154, 28, 42), (232, 194, 92)),    # blackjack (crimson casino velvet)
            ((96, 74, 54), (216, 190, 136)),    # generic (warm walnut/linen for 3rd-party games)
        ]
        return chair_palettes[index - 920]
    return colors[index % len(colors)]


def models() -> dict[int, str]:
    result: dict[int, str] = {}
    pieces = ("pawn", "knight", "bishop", "rook", "queen", "king")
    for index, piece in enumerate(pieces):
        result[100 + index] = f"chess-white-{piece}"
        result[106 + index] = f"chess-black-{piece}"
    for value, name in enumerate(("red-man", "red-king", "black-man", "black-king"), 201):
        result[value] = f"checkers-{name}"
    for value, color in enumerate(("red", "yellow", "blue", "green"), 301):
        result[value] = f"ludo-{color}"
    for value, color in enumerate(("red", "yellow", "blue", "green", "purple", "orange"), 401):
        result[value] = f"chinese-{color}"
    result[501] = "monopoly-house"
    result[505] = "monopoly-hotel"
    for value, color in enumerate(("red", "yellow", "blue", "green", "purple", "white"), 506):
        result[value] = f"monopoly-token-{color}"
    result[601] = "uno-draw-pile"
    for value in range(602, 656):
        result[value] = f"uno-card-{value - 602}"
    result[658] = "uno-call"
    result[659] = "uno-pass"
    result[660] = "table-wood"
    result[661] = "uno-wild-red"
    result[662] = "uno-wild-yellow"
    result[663] = "uno-wild-green"
    result[664] = "uno-wild-blue"
    result[665] = "table-leg"
    result[666] = "card-edge"
    result[700] = "solitaire-slot"
    result[701] = "solitaire-deck"
    for value in range(702, 754):
        result[value] = f"solitaire-card-{value - 702}"
    for value in range(801, 810):
        result[value] = f"sudoku-{value - 800}"
    for value in range(811, 820):
        result[value] = f"sudoku-clue-{value - 810}"
    result[900] = "gamecraft-control"
    result[901] = "dice"
    result[902] = "chess-move-marker"
    result[903] = "chess-selected-marker"
    result[904] = "action-buy"
    result[905] = "action-skip"
    result[906] = "action-end"
    result[907] = "action-cancel"
    for value, game in enumerate(
        ("chess", "ludo", "chinese-checkers", "checkers", "monopoly", "uno", "solitaire", "sudoku", "blackjack", "generic"),
        910,
    ):
        result[value] = f"table-{game}"
        result[920 + value - 910] = f"chair-{game}"
    for face in range(1, 7):
        result[930 + face] = f"dice-{face}"
    # Blackjack casino chips, shoe & action pads
    result[1000] = "blackjack-chip-10"
    result[1001] = "blackjack-chip-25"
    result[1002] = "blackjack-chip-50"
    result[1003] = "blackjack-chip-100"
    result[1004] = "blackjack-chip-250"
    result[1005] = "blackjack-shoe"
    result[1010] = "action-hit"
    result[1011] = "action-stand"
    result[1012] = "action-double"
    result[1013] = "action-split"
    result[1014] = "action-deal"
    result[1015] = "action-insurance"
    result[1016] = "action-surrender"
    result.update({1020: "table-roulette", 1021: "chair-roulette", 1022: "roulette-wheel", 1023: "roulette-ball"})
    return result


def display_settings(name: str) -> dict:
    gui_scale = [0.62, 0.62, 0.62]
    gui_rot = [30, 225, 0]
    gui_trans = [0, 0, 0]
    if name.startswith("roulette-"):
        gui_rot = [90, 0, 0]
        gui_scale = [0.92, 0.92, 0.92]
    elif name.startswith("chess-") and name not in ("chess-move-marker", "chess-selected-marker"):
        gui_scale = [0.42, 0.42, 0.42]
        gui_trans = [0, -2.5, 0]
    elif name.startswith("uno-card-") or name.startswith("solitaire-card-"):
        gui_rot = [90, 0, 0]
        gui_scale = [0.95, 0.95, 0.95]
    elif name.startswith("table-") and name not in ("table-wood", "table-leg"):
        gui_scale = [0.58, 0.58, 0.58]
        gui_trans = [0, 1.5, 0]
    return {
        "gui": {"rotation": gui_rot, "translation": gui_trans, "scale": gui_scale},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.5, 0.5, 0.5]},
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
        "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.45, 0.45, 0.45]},
        "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 0, 0], "scale": [0.4, 0.4, 0.4]},
    }


def item_model(name: str) -> dict:
    if name.startswith("chess-") and name not in ("chess-move-marker", "chess-selected-marker"):
        _, side, piece = name.split("-", 2)
        model = json.loads((REFERENCE_MODELS / f"{side}_{piece}.json").read_text())
        model["textures"] = {
            key: value if ":" in value else f"minecraft:{value}"
            for key, value in model["textures"].items()
        }
        model["display"] = display_settings(name)
        return model

    textures = {"particle": f"gamecraft:item/{name}", "piece": f"gamecraft:item/{name}"}
    if name.startswith("table-") and name not in ("table-wood", "table-leg"):
        textures.update({"board": f"gamecraft:item/{name}", "side": "gamecraft:item/table-wood"})
    elif name.startswith("chair-") or name == "roulette-wheel":
        textures.update({"wood": "gamecraft:item/table-wood"})
    elif name.startswith("uno-card-") or name.startswith("solitaire-card-") or name in ("uno-draw-pile", "solitaire-deck"):
        textures.update({"edge": "gamecraft:item/card-edge"})
    elements = geometry(name)
    return {
        "textures": textures,
        "elements": elements,
        "display": display_settings(name),
    }


def write_item_definition(folder: Path, name: str) -> None:
    item_path = folder / f"assets/gamecraft/items/{name}.json"
    item_path.parent.mkdir(parents=True, exist_ok=True)
    item_path.write_text(json.dumps({
        "model": {
            "type": "minecraft:model",
            "model": f"gamecraft:item/{name}",
        }
    }, separators=(",", ":")) + "\n")


def write_modern_pack(folder: Path) -> None:
    if folder.exists():
        shutil.rmtree(folder)
    (folder / "assets/gamecraft/lang").mkdir(parents=True, exist_ok=True)
    (folder / "assets/gamecraft/lang/en_us.json").write_text(
        json.dumps({"item.gamecraft.piece": "GameCraft piece"}, indent=2) + "\n"
    )
    pack = {
        "pack_format": 75,
        "supported_formats": {"min_inclusive": 46, "max_inclusive": 99},
        "min_format": [46, 0],
        "max_format": [99, 0],
        "description": "GameCraft 3D boards and tabletop pieces (Java 1.21.11–26.3)",
    }
    (folder / "pack.mcmeta").write_text(json.dumps({"pack": pack}, indent=2) + "\n")

    ids = models()
    entries = []
    for model_id, name in sorted(ids.items()):
        model_path = folder / f"assets/gamecraft/models/item/{name}.json"
        model_path.parent.mkdir(parents=True, exist_ok=True)
        model_path.write_text(json.dumps(item_model(name), separators=(",", ":")) + "\n")
        write_item_definition(folder, name)
        base, accent = palette(model_id)
        texture = folder / f"assets/gamecraft/textures/item/{name}.png"
        if "roulette" in name:
            texture.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(ROULETTE_TEXTURES / texture.name, texture)
        elif not name.startswith("chess-") or name in ("chess-move-marker", "chess-selected-marker"):
            png(texture, base, accent, model_id, name)
        entries.append((model_id, name))

    if THIRD_PARTY_NOTICE.exists():
        notice_destination = folder / "LICENSES/WannaPlayChess-MIT.txt"
        notice_destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(THIRD_PARTY_NOTICE, notice_destination)

    item_definition = {
        "model": {
            "type": "minecraft:range_dispatch",
            "property": "minecraft:custom_model_data",
            "index": 0,
            "entries": [
                {"threshold": model_id, "model": {"type": "minecraft:model", "model": f"gamecraft:item/{name}"}}
                for model_id, name in entries
            ],
            "fallback": {"type": "minecraft:model", "model": "minecraft:item/paper"},
        }
    }
    target = folder / "assets/minecraft/items/paper.json"
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(item_definition, indent=2) + "\n")

    # Generate BetterChat-compatible country flag font (248 countries + Earth), Rhea 2D board sprite fonts,
    # and custom pixel-art emoji icon font (`gamecraft:icons`, 64 icons)
    import generate_2d_and_flags
    import generate_icons_font
    generate_2d_and_flags.generate_all(folder)
    icon_count = generate_icons_font.make_icons_font(folder)
    print(f"Generated GameCraft custom emoji icons font ({icon_count} icons).")

    if TWEMOJI_NOTICE.exists():
        dst = folder / "LICENSES/BetterChat-Twemoji-NOTICE.md"
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(TWEMOJI_NOTICE, dst)
    if TWEMOJI_LICENSE.exists():
        dst = folder / "LICENSES/Twemoji-CC-BY-4.0.txt"
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(TWEMOJI_LICENSE, dst)

    sync_client_mods(folder)
    write_bedrock_pack(ROOT / "bedrock-compiled", folder, ids)
    write_geyser_mappings_json(ROOT / "geyser-mappings/gamecraft-mappings.json", ids)


def _combined_notice_text() -> str:
    parts = []
    if THIRD_PARTY_NOTICE.exists():
        parts.append("=== WannaPlayChess? 3D Chess Piece Models (MIT) ===\n" + THIRD_PARTY_NOTICE.read_text(encoding="utf-8").strip())
    if TWEMOJI_NOTICE.exists():
        parts.append("=== BetterChat / Twemoji Country Flags (CC BY 4.0) ===\n" + TWEMOJI_NOTICE.read_text(encoding="utf-8").strip())
    return "\n\n".join(parts) + "\n"


def sync_client_mods(source: Path) -> None:
    repo_root = ROOT.parents[3]
    notice_text = _combined_notice_text()
    for group_dir, targets in (("client-mods", CLIENT_MOD_TARGETS), ("neoforge-mods", NEOFORGE_MOD_TARGETS)):
        for target in targets:
            res_root = repo_root / group_dir / target / "src/main/resources"
            if not res_root.exists():
                continue
            mod_assets = res_root / "assets/gamecraft"
            if mod_assets.exists():
                shutil.rmtree(mod_assets)
            shutil.copytree(source / "assets/gamecraft", mod_assets)
            notice_file = res_root / "META-INF/NOTICE"
            notice_file.parent.mkdir(parents=True, exist_ok=True)
            notice_file.write_text(notice_text, encoding="utf-8")


def draw_chess_icon(path: Path, name: str) -> None:
    """Use crisp Chess-Vs-Gemini Staunton sprites for Bedrock/Geyser items and Cumulus Forms (with PIL fallback)."""
    from PIL import Image, ImageDraw

    ref_png = ROOT.parent / "reference-assets/chess-2d" / f"{name}.png"
    if ref_png.is_file():
        Image.open(ref_png).convert("RGBA").resize((64, 64), Image.Resampling.LANCZOS).save(path)
        return

    is_white = "white" in name
    fill = (244, 238, 220, 255) if is_white else (46, 48, 56, 255)
    outline = (58, 48, 38, 255) if is_white else (188, 192, 206, 255)
    accent = (206, 178, 118, 255) if is_white else (112, 118, 134, 255)
    img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # Pedestal base
    d.rounded_rectangle((12, 50, 52, 58), radius=3, fill=fill, outline=outline, width=2)
    d.rectangle((16, 45, 48, 50), fill=accent, outline=outline, width=2)
    if name.endswith("pawn"):
        d.polygon(((22, 45), (42, 45), (37, 26), (27, 26)), fill=fill, outline=outline)
        d.ellipse((22, 12, 42, 30), fill=fill, outline=outline, width=2)
    elif name.endswith("rook"):
        d.rectangle((20, 20, 44, 45), fill=fill, outline=outline, width=2)
        for bx in (18, 28, 38):
            d.rectangle((bx, 11, bx + 8, 21), fill=fill, outline=outline, width=2)
    elif name.endswith("knight"):
        d.polygon(((18, 45), (44, 45), (46, 24), (36, 11), (20, 18), (18, 28), (28, 28)),
                  fill=fill, outline=outline)
        d.ellipse((27, 17, 31, 21), fill=outline)
    elif name.endswith("bishop"):
        d.polygon(((20, 45), (44, 45), (38, 22), (26, 22)), fill=fill, outline=outline)
        d.ellipse((22, 11, 42, 29), fill=fill, outline=outline, width=2)
        d.ellipse((29, 6, 35, 12), fill=accent, outline=outline, width=1)
    elif name.endswith("queen"):
        d.polygon(((18, 45), (46, 45), (42, 22), (22, 22)), fill=fill, outline=outline)
        d.polygon(((16, 22), (20, 10), (27, 19), (32, 8), (37, 19), (44, 10), (48, 22)),
                  fill=accent, outline=outline)
    else:  # king
        d.polygon(((19, 45), (45, 45), (40, 20), (24, 20)), fill=fill, outline=outline)
        d.rectangle((29, 6, 35, 20), fill=accent, outline=outline, width=1)
        d.rectangle((24, 10, 40, 15), fill=accent, outline=outline, width=1)
    img.save(path)


def human_name(model_name: str) -> str:
    return " ".join(part.upper() if part == "uno" else part.capitalize() for part in model_name.split("-"))


def write_bedrock_pack(bedrock_dir: Path, java_dir: Path, ids: dict[int, str]) -> None:
    """Compile a complete All-In-One Bedrock/Geyser .mcpack with all item icons and item_texture.json."""
    from PIL import Image, ImageDraw

    if bedrock_dir.exists():
        shutil.rmtree(bedrock_dir)
    items_tex_dir = bedrock_dir / "textures/items"
    texts_dir = bedrock_dir / "texts"
    items_tex_dir.mkdir(parents=True, exist_ok=True)
    texts_dir.mkdir(parents=True, exist_ok=True)

    manifest = {
        "format_version": 2,
        "header": {
            "name": "GameCraft All-In-One (Bedrock/Geyser)",
            "description": "GameCraft tabletop textures, custom items, and UI icons for GeyserMC",
            "uuid": "0fe9e1f9-cb0f-4a78-8e94-5a2450a4c18a",
            "version": [1, 2, 1],
            "min_engine_version": [1, 21, 0],
        },
        "modules": [
            {
                "type": "resources",
                "uuid": "d7fd0dc8-8d42-49c5-b18a-d9e6c16779c4",
                "version": [1, 2, 1],
            }
        ],
        "metadata": {
            "authors": ["TIS199"],
            "license": "LGPL-3.0-only",
        },
    }
    (bedrock_dir / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")

    # Pack icon (128x128)
    icon = Image.new("RGBA", (128, 128), (34, 74, 52, 255))
    idraw = ImageDraw.Draw(icon)
    draw_table_frame(idraw, 128, (36, 92, 58))
    draw_glyph(idraw, "GC", 64, 64, 6, (250, 218, 92), shadow=(24, 32, 26))
    icon.save(bedrock_dir / "pack_icon.png")

    texture_data: dict[str, dict] = {}
    lang_lines = [
        "pack.name=GameCraft All-In-One (Bedrock/Geyser)",
        "pack.description=GameCraft tabletop textures and custom items for GeyserMC",
    ]

    for _, name in sorted(ids.items()):
        safe = name.replace("-", "_")
        tex_key = f"gamecraft_{safe}"
        src_png = java_dir / f"assets/gamecraft/textures/item/{name}.png"
        dst_png = items_tex_dir / f"{tex_key}.png"
        if src_png.is_file():
            # Preserve portrait 5:7 aspect ratio on square Bedrock UI icons for UNO/Solitaire cards!
            if name.startswith("uno-card-") or name.startswith("solitaire-card-") or name in ("uno-draw-pile", "solitaire-deck", "solitaire-slot"):
                raw = Image.open(src_png).convert("RGBA").resize((90, 126), Image.Resampling.LANCZOS)
                square = Image.new("RGBA", (128, 128), (0, 0, 0, 0))
                square.paste(raw, (19, 1), raw)
                square.save(dst_png)
            else:
                shutil.copy2(src_png, dst_png)
        else:
            draw_chess_icon(dst_png, name)
        texture_data[tex_key] = {"textures": f"textures/items/{tex_key}"}
        lang_lines.append(f"item.gamecraft:{safe}.name={human_name(name)}")

    item_texture = {
        "resource_pack_name": "gamecraft",
        "texture_name": "atlas.items",
        "texture_data": texture_data,
    }
    (bedrock_dir / "textures/item_texture.json").write_text(json.dumps(item_texture, indent=2) + "\n")
    (texts_dir / "en_US.lang").write_text("\n".join(lang_lines) + "\n")
    (texts_dir / "languages.json").write_text(json.dumps(["en_US"], indent=2) + "\n")
    if THIRD_PARTY_NOTICE.exists():
        notice_dst = bedrock_dir / "LICENSES/WannaPlayChess-MIT.txt"
        notice_dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(THIRD_PARTY_NOTICE, notice_dst)


def write_geyser_mappings_json(target: Path, ids: dict[int, str]) -> None:
    """Write valid Geyser v2 JSON custom item mappings for standalone custom_mappings/ installations."""
    target.parent.mkdir(parents=True, exist_ok=True)
    paper_items = []
    for model_id, name in sorted(ids.items()):
        safe = name.replace("-", "_")
        paper_items.append({
            "type": "definition",
            "bedrock_identifier": f"gamecraft:{safe}",
            "display_name": human_name(name),
            "model": f"gamecraft:{name}",
            "custom_model_data": model_id,
            "bedrock_options": {
                "icon": f"gamecraft_{safe}",
                "allow_offhand": True,
            },
        })
    payload = {
        "format_version": 2,
        "items": {
            "minecraft:paper": paper_items,
        },
    }
    target.write_text(json.dumps(payload, indent=2) + "\n")


if __name__ == "__main__":
    write_modern_pack(ROOT / "java-modern")
