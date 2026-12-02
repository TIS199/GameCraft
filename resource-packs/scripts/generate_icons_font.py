#!/usr/bin/env python3
"""
Generates GameCraft's custom pixel-art emoji & icon bitmap font (`gamecraft:icons`, PUA U+E700..U+E73F)
so every emoji and game symbol used in chat, dialogs, bossbars, tablists, actionbars, and toasts
renders as a crisp full-color custom Minecraft texture instead of missing tofu boxes.

Matches `mod-common/.../text/GameCraftIcons.java` 1:1.
"""
from __future__ import annotations

import json
from pathlib import Path
from PIL import Image, ImageDraw

ICONS_BASE = 0xE700

# Ordered list matching GameCraftIcons.java 1:1 (index -> U+E700 + index)
ICON_NAMES = [
    "trophy",         # 0xE700
    "fire",           # 0xE701
    "dice",           # 0xE702
    "joker",          # 0xE703
    "top_hat",        # 0xE704
    "stopwatch",      # 0xE705
    "hourglass",      # 0xE706
    "warning",        # 0xE707
    "lightning",      # 0xE708
    "boom",           # 0xE709
    "map",            # 0xE70A
    "coffee",         # 0xE70B
    "numbers",        # 0xE70C
    "gear",           # 0xE70D
    "robot",          # 0xE70E
    "globe",          # 0xE70F
    "police",         # 0xE710
    "house",          # 0xE711
    "lock",           # 0xE712
    "unlock",         # 0xE713
    "money_bag",      # 0xE714
    "gamepad",        # 0xE715
    "chat",           # 0xE716
    "medal_gold",     # 0xE717
    "medal_silver",   # 0xE718
    "medal_bronze",   # 0xE719
    "bank",           # 0xE71A
    "search",         # 0xE71B
    "flying_money",   # 0xE71C
    "cash",           # 0xE71D
    "handshake",      # 0xE71E
    "bell",           # 0xE71F
    "flag_white",     # 0xE720
    "envelope",       # 0xE721
    "check",          # 0xE722
    "cross",          # 0xE723
    "play",           # 0xE724
    "skip",           # 0xE725
    "download",       # 0xE726
    "undo",           # 0xE727
    "refresh",        # 0xE728
    "infinity",       # 0xE729
    "sparkle",        # 0xE72A
    "chip",           # 0xE72B
    "suit_heart",     # 0xE72C
    "suit_diamond",   # 0xE72D
    "suit_club",      # 0xE72E
    "suit_spade",     # 0xE72F
    "chess_w_king",   # 0xE730
    "chess_w_queen",  # 0xE731
    "chess_w_rook",   # 0xE732
    "chess_w_bishop", # 0xE733
    "chess_w_knight", # 0xE734
    "chess_b_king",   # 0xE735
    "chess_b_queen",  # 0xE736
    "chess_b_rook",   # 0xE737
    "chess_b_bishop", # 0xE738
    "chess_b_knight", # 0xE739
    "chess_pawn",     # 0xE73A
    "checker_disc",   # 0xE73B
    "star",           # 0xE73C (tintable)
    "diamond_bullet", # 0xE73D (tintable)
    "arrow_left",     # 0xE73E (tintable)
    "arrow_right",    # 0xE73F (tintable)
]

OUTLINE = (24, 24, 30, 255)
WHITE = (255, 255, 255, 255)
CREAM = (248, 244, 232, 255)
GOLD = (255, 212, 59, 255)
GOLD_DARK = (212, 148, 28, 255)
GOLD_LIGHT = (255, 240, 150, 255)
SILVER = (214, 222, 232, 255)
SILVER_DARK = (134, 146, 162, 255)
BRONZE = (214, 134, 72, 255)
BRONZE_DARK = (146, 80, 36, 255)
RED = (232, 62, 68, 255)
RED_DARK = (156, 30, 38, 255)
ORANGE = (255, 146, 43, 255)
GREEN = (81, 207, 102, 255)
GREEN_DARK = (38, 134, 62, 255)
BLUE = (77, 171, 247, 255)
BLUE_DARK = (38, 98, 182, 255)
CYAN = (99, 230, 190, 255)
PURPLE = (204, 93, 232, 255)
BROWN = (142, 88, 48, 255)
BROWN_DARK = (86, 50, 26, 255)
DARK = (44, 48, 58, 255)
MID = (104, 114, 128, 255)


def _new() -> tuple[Image.Image, ImageDraw.ImageDraw]:
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    return im, ImageDraw.Draw(im)


def _add_outline(im: Image.Image, color: tuple[int, int, int, int] = OUTLINE) -> Image.Image:
    w, h = im.size
    out = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    opx = out.load()
    for y in range(h):
        for x in range(w):
            if px[x, y][3] > 0:
                opx[x, y] = px[x, y]
                continue
            for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < w and 0 <= ny < h and px[nx, ny][3] > 120:
                    opx[x, y] = color
                    break
    return out


def _draw_grid(rows: list[str], palette: dict[str, tuple[int, int, int, int]], outline: bool = True) -> Image.Image:
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    for y, row in enumerate(rows[:16]):
        for x, ch in enumerate(row[:16]):
            col = palette.get(ch)
            if col is not None:
                px[x, y] = col
    return _add_outline(im) if outline else im


def _chess_sprite(ref_dir: Path, filename: str, fallback_white: bool, kind: str) -> Image.Image:
    ref = ref_dir / filename
    if ref.is_file():
        src = Image.open(ref).convert("RGBA")
        bbox = src.getbbox()
        if bbox:
            src = src.crop(bbox)
        out = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
        scale = min(14.0 / max(1, src.width), 14.0 / max(1, src.height))
        nw = max(1, round(src.width * scale))
        nh = max(1, round(src.height * scale))
        resized = src.resize((nw, nh), Image.Resampling.LANCZOS)
        out.paste(resized, ((16 - nw) // 2, (16 - nh) // 2), resized)
        return _add_outline(out, (230, 232, 240, 210) if not fallback_white else OUTLINE)
    # Clean crisp fallback silhouette
    im, d = _new()
    fg = CREAM if fallback_white else DARK
    ac = GOLD if fallback_white else SILVER
    d.rectangle((4, 12, 11, 14), fill=fg)
    d.rectangle((5, 6, 10, 12), fill=fg)
    if kind == "king":
        d.rectangle((7, 1, 8, 5), fill=ac)
        d.rectangle((5, 2, 10, 3), fill=ac)
    elif kind == "queen":
        d.polygon(((4, 6), (5, 2), (7, 5), (8, 2), (10, 5), (11, 2), (11, 6)), fill=ac)
    elif kind == "rook":
        d.rectangle((4, 2, 11, 6), fill=fg)
        d.rectangle((6, 2, 6, 3), fill=(0, 0, 0, 0))
        d.rectangle((9, 2, 9, 3), fill=(0, 0, 0, 0))
    elif kind == "bishop":
        d.ellipse((5, 2, 10, 7), fill=fg)
        d.point((7, 1), fill=ac)
    elif kind == "knight":
        d.polygon(((4, 11), (11, 11), (11, 5), (8, 2), (4, 4), (4, 6), (7, 6)), fill=fg)
    else:
        d.ellipse((5, 3, 10, 8), fill=fg)
    return _add_outline(im, (220, 224, 234, 220) if not fallback_white else OUTLINE)


def _render_icon(name: str, ref_dir: Path) -> Image.Image:
    if name == "trophy":
        return _draw_grid([
            "................",
            "...YYYYYYYYYY...",
            "..YLLYYYYYYDDY..",
            ".Y.YLLYYYYDDY.Y.",
            ".Y.YLLYYYYDDY.Y.",
            "..YYLYYYYYDDYY..",
            "....YYYYYDDY....",
            ".....YYYDDY.....",
            "......YYDY......",
            "......YYDY......",
            ".....YYYYYY.....",
            "....BBBBBBBB....",
            "...BBBBBBBBBB...",
            "...BBBBBBBBBB...",
            "................",
            "................",
        ], {"Y": GOLD, "L": GOLD_LIGHT, "D": GOLD_DARK, "B": BROWN})

    if name == "fire":
        return _draw_grid([
            "................",
            ".......R........",
            "......RRO.......",
            ".....RROOR......",
            "....RROOORR.....",
            "...RROOYOORR....",
            "...ROOYYYOOR....",
            "..RROYYLYOORR...",
            "..ROYYLLYYOOR...",
            "..ROYYLLYYOOR...",
            "..RROYYYYOORR...",
            "...RROOYOORR....",
            "....RRROORR.....",
            ".....RRRRR......",
            "................",
            "................",
        ], {"R": RED, "O": ORANGE, "Y": GOLD, "L": GOLD_LIGHT})

    if name == "dice":
        im, d = _new()
        d.rounded_rectangle((2, 2, 13, 13), radius=2, fill=CREAM, outline=OUTLINE, width=1)
        d.rectangle((3, 12, 12, 12), fill=SILVER)
        for px, py in ((5, 5), (10, 5), (7, 7), (5, 10), (10, 10)):
            d.rectangle((px, py, px + 1, py + 1), fill=RED if (px, py) == (7, 7) else DARK)
        return im

    if name == "joker":
        im, d = _new()
        d.rounded_rectangle((3, 1, 12, 14), radius=2, fill=CREAM, outline=OUTLINE, width=1)
        d.rectangle((5, 3, 10, 12), fill=RED)
        d.ellipse((6, 5, 9, 10), fill=GOLD)
        d.point((7, 7), fill=BLUE)
        d.point((8, 8), fill=GREEN)
        return im

    if name == "top_hat":
        return _draw_grid([
            "................",
            "................",
            "....DDDDDDDD....",
            "....DMMDDDDD....",
            "....DMMDDDDD....",
            "....DMMDDDDD....",
            "....DMMDDDDD....",
            "....DMMDDDDD....",
            "....RRRRRRRR....",
            "....RRRRRRRR....",
            ".DDDDDDDDDDDDDD.",
            ".DDDDDDDDDDDDDD.",
            "................",
            "................",
            "................",
            "................",
        ], {"D": DARK, "M": MID, "R": RED})

    if name == "stopwatch":
        im, d = _new()
        d.rectangle((6, 1, 9, 2), fill=GOLD)
        d.rectangle((7, 3, 8, 3), fill=SILVER_DARK)
        d.ellipse((2, 3, 13, 14), fill=SILVER, outline=OUTLINE, width=1)
        d.ellipse((4, 5, 11, 12), fill=CREAM)
        d.line((7, 8, 7, 5), fill=RED, width=1)
        d.line((7, 8, 10, 8), fill=DARK, width=1)
        return im

    if name == "hourglass":
        return _draw_grid([
            "................",
            "...BBBBBBBBBB...",
            "....CCCCCCCC....",
            "....CYYYYYYC....",
            ".....CYYYYC.....",
            "......CYYC......",
            ".......CY.......",
            ".......CY.......",
            "......CYYC......",
            ".....C.YY.C.....",
            "....C.YYYY.C....",
            "....CYYYYYYC....",
            "...BBBBBBBBBB...",
            "................",
            "................",
            "................",
        ], {"B": BROWN, "C": BLUE, "Y": GOLD})

    if name == "warning":
        im, d = _new()
        d.polygon(((7, 2), (14, 13), (1, 13)), fill=GOLD, outline=OUTLINE)
        d.rectangle((7, 6, 8, 9), fill=DARK)
        d.rectangle((7, 11, 8, 12), fill=DARK)
        return im

    if name == "lightning":
        return _draw_grid([
            "................",
            "........YYY.....",
            ".......YLLY.....",
            "......YLLY......",
            ".....YLLY.......",
            "....YLLYYYYY....",
            "....YYYYYLLY....",
            "........YLY.....",
            ".......YLY......",
            "......YLY.......",
            ".....YLY........",
            "....YLY.........",
            "....YY..........",
            "................",
            "................",
            "................",
        ], {"Y": GOLD, "L": GOLD_LIGHT})

    if name == "boom":
        im, d = _new()
        d.polygon(((7, 1), (9, 5), (14, 4), (11, 8), (14, 12), (9, 11), (7, 14), (5, 11), (1, 12), (4, 8), (1, 4), (6, 5)),
                  fill=ORANGE, outline=RED_DARK)
        d.ellipse((5, 5, 10, 10), fill=GOLD_LIGHT)
        return im

    if name == "map":
        im, d = _new()
        d.rectangle((2, 2, 13, 13), fill=CREAM, outline=BROWN_DARK, width=1)
        d.rectangle((4, 4, 7, 8), fill=GREEN)
        d.rectangle((8, 6, 11, 11), fill=BLUE)
        d.rectangle((5, 9, 7, 11), fill=GOLD)
        d.line((6, 2, 6, 13), fill=BROWN, width=1)
        d.line((10, 2, 10, 13), fill=BROWN, width=1)
        return im

    if name == "coffee":
        im, d = _new()
        d.line((5, 2, 5, 4), fill=SILVER, width=1)
        d.line((8, 1, 8, 4), fill=SILVER, width=1)
        d.rounded_rectangle((3, 6, 11, 13), radius=2, fill=CREAM, outline=OUTLINE, width=1)
        d.rectangle((4, 7, 10, 8), fill=BROWN)
        d.arc((10, 7, 14, 11), -90, 90, fill=CREAM, width=1)
        return _add_outline(im)

    if name == "numbers":
        im, d = _new()
        d.rounded_rectangle((1, 1, 14, 14), radius=2, fill=BLUE_DARK, outline=OUTLINE, width=1)
        d.rectangle((3, 3, 6, 6), fill=BLUE)
        d.rectangle((9, 3, 12, 6), fill=CYAN)
        d.rectangle((3, 9, 6, 12), fill=GOLD)
        d.rectangle((9, 9, 12, 12), fill=GREEN)
        return im

    if name == "gear":
        im, d = _new()
        for px, py in ((7, 2), (7, 13), (2, 7), (13, 7), (3, 3), (12, 3), (3, 12), (12, 12)):
            d.rectangle((px - 1, py - 1, px + 1, py + 1), fill=SILVER)
        d.ellipse((3, 3, 12, 12), fill=SILVER)
        d.ellipse((6, 6, 9, 9), fill=(0, 0, 0, 0))
        return _add_outline(im)

    if name == "robot":
        im, d = _new()
        d.rectangle((7, 1, 8, 3), fill=GOLD)
        d.rounded_rectangle((2, 4, 13, 13), radius=2, fill=SILVER, outline=OUTLINE, width=1)
        d.rectangle((4, 6, 6, 8), fill=CYAN)
        d.rectangle((9, 6, 11, 8), fill=CYAN)
        d.rectangle((5, 10, 10, 11), fill=DARK)
        return im

    if name == "globe":
        im, d = _new()
        d.ellipse((2, 2, 13, 13), fill=BLUE, outline=OUTLINE, width=1)
        d.rectangle((4, 4, 7, 7), fill=GREEN)
        d.rectangle((9, 5, 11, 8), fill=GREEN)
        d.rectangle((6, 9, 9, 11), fill=GREEN)
        return im

    if name == "police":
        im, d = _new()
        d.rectangle((6, 3, 7, 4), fill=RED)
        d.rectangle((8, 3, 9, 4), fill=BLUE)
        d.rectangle((3, 5, 12, 8), fill=CREAM)
        d.rectangle((2, 8, 13, 11), fill=DARK)
        d.rectangle((4, 6, 11, 7), fill=BLUE)
        d.rectangle((3, 11, 5, 13), fill=OUTLINE)
        d.rectangle((10, 11, 12, 13), fill=OUTLINE)
        return _add_outline(im)

    if name == "house":
        im, d = _new()
        d.polygon(((7, 2), (14, 7), (1, 7)), fill=RED, outline=OUTLINE)
        d.rectangle((3, 7, 12, 13), fill=CREAM, outline=OUTLINE)
        d.rectangle((6, 9, 9, 13), fill=BROWN)
        return im

    if name in ("lock", "unlock"):
        im, d = _new()
        if name == "lock":
            d.arc((4, 2, 11, 9), 180, 0, fill=SILVER, width=2)
        else:
            d.arc((6, 1, 13, 8), 180, 0, fill=SILVER, width=2)
        d.rounded_rectangle((3, 7, 12, 14), radius=2, fill=GOLD, outline=OUTLINE, width=1)
        d.rectangle((7, 9, 8, 12), fill=DARK)
        return _add_outline(im)

    if name == "money_bag":
        im, d = _new()
        d.rectangle((5, 2, 10, 4), fill=GOLD_DARK)
        d.rectangle((6, 4, 9, 5), fill=RED)
        d.ellipse((2, 5, 13, 14), fill=GOLD, outline=OUTLINE, width=1)
        d.rectangle((7, 7, 8, 12), fill=GREEN_DARK)
        d.rectangle((6, 8, 9, 9), fill=GREEN_DARK)
        d.rectangle((6, 10, 9, 11), fill=GREEN_DARK)
        return _add_outline(im)

    if name == "gamepad":
        im, d = _new()
        d.rounded_rectangle((1, 5, 14, 12), radius=3, fill=DARK, outline=OUTLINE, width=1)
        d.rectangle((3, 8, 6, 9), fill=CREAM)
        d.rectangle((4, 7, 5, 10), fill=CREAM)
        d.point((11, 7), fill=RED)
        d.point((12, 8), fill=BLUE)
        d.point((10, 8), fill=GOLD)
        d.point((11, 9), fill=GREEN)
        return im

    if name == "chat":
        im, d = _new()
        d.rounded_rectangle((2, 2, 13, 11), radius=3, fill=CREAM, outline=OUTLINE, width=1)
        d.polygon(((4, 11), (4, 14), (8, 11)), fill=CREAM, outline=OUTLINE)
        d.rectangle((5, 6, 6, 7), fill=BLUE)
        d.rectangle((7, 6, 8, 7), fill=BLUE)
        d.rectangle((9, 6, 10, 7), fill=BLUE)
        return im

    if name in ("medal_gold", "medal_silver", "medal_bronze"):
        col, dark = {
            "medal_gold": (GOLD, GOLD_DARK),
            "medal_silver": (SILVER, SILVER_DARK),
            "medal_bronze": (BRONZE, BRONZE_DARK),
        }[name]
        im, d = _new()
        d.polygon(((4, 1), (7, 1), (8, 6), (5, 6)), fill=RED)
        d.polygon(((11, 1), (8, 1), (7, 6), (10, 6)), fill=BLUE)
        d.ellipse((3, 5, 12, 14), fill=col, outline=OUTLINE, width=1)
        d.ellipse((5, 7, 10, 12), fill=dark)
        d.rectangle((7, 8, 8, 11), fill=WHITE)
        return _add_outline(im)

    if name == "bank":
        im, d = _new()
        d.polygon(((7, 2), (14, 5), (1, 5)), fill=SILVER, outline=OUTLINE)
        for cx in (3, 6, 9, 11):
            d.rectangle((cx, 6, cx + 1, 11), fill=CREAM)
        d.rectangle((2, 12, 13, 14), fill=SILVER_DARK, outline=OUTLINE)
        return _add_outline(im)

    if name == "search":
        im, d = _new()
        d.ellipse((2, 2, 10, 10), fill=BLUE, outline=SILVER, width=2)
        d.ellipse((4, 4, 8, 8), fill=CYAN)
        d.line((10, 10, 13, 13), fill=BROWN, width=2)
        return _add_outline(im)

    if name == "flying_money":
        im, d = _new()
        d.polygon(((1, 5), (4, 3), (4, 8)), fill=CREAM)
        d.polygon(((14, 5), (11, 3), (11, 8)), fill=CREAM)
        d.rectangle((3, 5, 12, 11), fill=GREEN, outline=GREEN_DARK)
        d.ellipse((6, 6, 9, 10), fill=GOLD)
        return _add_outline(im)

    if name == "cash":
        im, d = _new()
        d.rounded_rectangle((1, 4, 14, 12), radius=1, fill=GREEN, outline=GREEN_DARK, width=1)
        d.rectangle((3, 6, 12, 10), fill=GREEN_DARK)
        d.ellipse((6, 6, 9, 10), fill=GOLD)
        return _add_outline(im)

    if name == "handshake":
        im, d = _new()
        d.rectangle((1, 6, 6, 10), fill=GOLD)
        d.rectangle((9, 6, 14, 10), fill=ORANGE)
        d.rectangle((5, 5, 10, 11), fill=GOLD_LIGHT)
        d.line((5, 8, 10, 8), fill=BROWN, width=1)
        return _add_outline(im)

    if name == "bell":
        im, d = _new()
        d.polygon(((7, 2), (11, 5), (13, 11), (2, 11), (4, 5)), fill=GOLD, outline=OUTLINE)
        d.rectangle((6, 12, 9, 13), fill=GOLD_DARK)
        return _add_outline(im)

    if name == "flag_white":
        im, d = _new()
        d.rectangle((3, 2, 4, 14), fill=BROWN)
        d.rectangle((5, 2, 13, 8), fill=CREAM, outline=SILVER_DARK)
        return _add_outline(im)

    if name == "envelope":
        im, d = _new()
        d.rounded_rectangle((1, 3, 14, 12), radius=1, fill=CREAM, outline=OUTLINE, width=1)
        d.line((2, 4, 7, 8), fill=GOLD_DARK, width=1)
        d.line((13, 4, 8, 8), fill=GOLD_DARK, width=1)
        return im

    if name == "check":
        return _draw_grid([
            "................",
            "................",
            "............GG..",
            "...........GGG..",
            "..........GGG...",
            ".........GGG....",
            "..GG....GGG.....",
            "..GGG..GGG......",
            "...GGGGGG.......",
            "....GGGG........",
            ".....GG.........",
            "................",
            "................",
            "................",
            "................",
            "................",
        ], {"G": GREEN})

    if name == "cross":
        return _draw_grid([
            "................",
            "................",
            "..RR........RR..",
            "..RRR......RRR..",
            "...RRR....RRR...",
            "....RRR..RRR....",
            ".....RRRRRR.....",
            "......RRRR......",
            ".....RRRRRR.....",
            "....RRR..RRR....",
            "...RRR....RRR...",
            "..RRR......RRR..",
            "..RR........RR..",
            "................",
            "................",
            "................",
        ], {"R": RED})

    if name == "play":
        im, d = _new()
        d.polygon(((4, 2), (13, 7), (4, 13)), fill=GREEN, outline=OUTLINE)
        return im

    if name == "skip":
        im, d = _new()
        d.polygon(((2, 3), (9, 7), (2, 12)), fill=GOLD)
        d.rectangle((10, 3, 12, 12), fill=GOLD)
        return _add_outline(im)

    if name == "download":
        im, d = _new()
        d.rectangle((6, 2, 9, 8), fill=CYAN)
        d.polygon(((3, 8), (12, 8), (7, 13)), fill=CYAN)
        d.rectangle((3, 13, 12, 14), fill=BLUE)
        return _add_outline(im)

    if name == "undo":
        im, d = _new()
        d.polygon(((2, 6), (6, 2), (6, 10)), fill=ORANGE)
        d.rectangle((6, 5, 11, 7), fill=ORANGE)
        d.rectangle((10, 7, 12, 12), fill=ORANGE)
        d.rectangle((6, 11, 11, 13), fill=ORANGE)
        return _add_outline(im)

    if name == "refresh":
        im, d = _new()
        d.arc((2, 2, 13, 13), 40, 330, fill=CYAN, width=2)
        d.polygon(((10, 2), (14, 2), (13, 6)), fill=CYAN)
        return _add_outline(im)

    if name == "infinity":
        im, d = _new()
        d.ellipse((1, 4, 8, 11), outline=CYAN, width=2)
        d.ellipse((7, 4, 14, 11), outline=BLUE, width=2)
        return _add_outline(im)

    if name == "sparkle":
        return _draw_grid([
            "................",
            ".......Y........",
            ".......Y........",
            "......YLY.......",
            "......YLY.......",
            ".....YLLLY......",
            "...YYLLLLLYY....",
            ".YYLLLLWLLLLYY..",
            "...YYLLLLLYY....",
            ".....YLLLY......",
            "......YLY.......",
            "......YLY.......",
            ".......Y........",
            ".......Y........",
            "................",
            "................",
        ], {"Y": GOLD, "L": GOLD_LIGHT, "W": WHITE})

    if name == "chip":
        im, d = _new()
        d.ellipse((1, 1, 14, 14), fill=RED, outline=OUTLINE, width=1)
        for px, py in ((7, 2), (7, 13), (2, 7), (13, 7)):
            d.rectangle((px, py, px + 1, py + 1), fill=WHITE)
        d.ellipse((4, 4, 11, 11), fill=GOLD, outline=CREAM, width=1)
        return im

    if name == "suit_heart":
        im, d = _new()
        d.ellipse((2, 3, 8, 9), fill=RED)
        d.ellipse((7, 3, 13, 9), fill=RED)
        d.polygon(((2, 7), (13, 7), (7, 13)), fill=RED)
        return _add_outline(im)

    if name == "suit_diamond":
        im, d = _new()
        d.polygon(((7, 2), (13, 7), (7, 13), (2, 7)), fill=RED)
        return _add_outline(im)

    if name == "suit_club":
        im, d = _new()
        d.ellipse((5, 2, 10, 7), fill=DARK)
        d.ellipse((2, 6, 7, 11), fill=DARK)
        d.ellipse((8, 6, 13, 11), fill=DARK)
        d.polygon(((7, 8), (8, 8), (10, 13), (5, 13)), fill=DARK)
        return _add_outline(im, (235, 238, 245, 230))

    if name == "suit_spade":
        im, d = _new()
        d.polygon(((7, 2), (13, 8), (2, 8)), fill=DARK)
        d.ellipse((2, 6, 8, 11), fill=DARK)
        d.ellipse((7, 6, 13, 11), fill=DARK)
        d.polygon(((7, 9), (8, 9), (10, 13), (5, 13)), fill=DARK)
        return _add_outline(im, (235, 238, 245, 230))

    if name == "chess_w_king":
        return _chess_sprite(ref_dir, "chess-white-king.png", True, "king")
    if name == "chess_w_queen":
        return _chess_sprite(ref_dir, "chess-white-queen.png", True, "queen")
    if name == "chess_w_rook":
        return _chess_sprite(ref_dir, "chess-white-rook.png", True, "rook")
    if name == "chess_w_bishop":
        return _chess_sprite(ref_dir, "chess-white-bishop.png", True, "bishop")
    if name == "chess_w_knight":
        return _chess_sprite(ref_dir, "chess-white-knight.png", True, "knight")
    if name == "chess_b_king":
        return _chess_sprite(ref_dir, "chess-black-king.png", False, "king")
    if name == "chess_b_queen":
        return _chess_sprite(ref_dir, "chess-black-queen.png", False, "queen")
    if name == "chess_b_rook":
        return _chess_sprite(ref_dir, "chess-black-rook.png", False, "rook")
    if name == "chess_b_bishop":
        return _chess_sprite(ref_dir, "chess-black-bishop.png", False, "bishop")
    if name == "chess_b_knight":
        return _chess_sprite(ref_dir, "chess-black-knight.png", False, "knight")
    if name == "chess_pawn":
        return _chess_sprite(ref_dir, "chess-white-pawn.png", True, "pawn")

    if name == "checker_disc":
        im, d = _new()
        d.ellipse((2, 3, 13, 12), fill=RED, outline=OUTLINE, width=1)
        d.ellipse((4, 5, 11, 10), outline=GOLD, width=1)
        return im

    # Tintable pure-white glyphs (inherit surrounding MiniMessage text color!)
    if name == "star":
        im, d = _new()
        d.polygon(((7, 1), (9, 5), (14, 6), (10, 9), (11, 14), (7, 11), (3, 14), (4, 9), (1, 6), (6, 5)), fill=WHITE)
        return im

    if name == "diamond_bullet":
        im, d = _new()
        d.polygon(((7, 3), (12, 8), (7, 13), (2, 8)), fill=WHITE)
        return im

    if name == "arrow_left":
        im, d = _new()
        d.polygon(((2, 7), (7, 3), (7, 12)), fill=WHITE)
        d.rectangle((7, 6, 13, 9), fill=WHITE)
        return im

    if name == "arrow_right":
        im, d = _new()
        d.polygon(((13, 7), (8, 3), (8, 12)), fill=WHITE)
        d.rectangle((2, 6, 8, 9), fill=WHITE)
        return im

    raise ValueError(f"Unknown icon name: {name}")


def make_icons_font(java_dir: Path) -> int:
    """Generates assets/gamecraft/textures/icons/*.png and assets/gamecraft/font/icons.json."""
    icons_dir = java_dir / "assets/gamecraft/textures/icons"
    icons_dir.mkdir(parents=True, exist_ok=True)
    ref_dir = Path(__file__).resolve().parent.parent / "src/main/reference-assets/chess-2d"

    providers = []
    for idx, name in enumerate(ICON_NAMES):
        im = _render_icon(name, ref_dir)
        im.save(icons_dir / f"{name}.png")
        providers.append({
            "type": "bitmap",
            "file": f"gamecraft:icons/{name}.png",
            "ascent": 8,
            "height": 9,
            "chars": [chr(ICONS_BASE + idx)],
        })

    font_path = java_dir / "assets/gamecraft/font/icons.json"
    font_path.parent.mkdir(parents=True, exist_ok=True)
    font_path.write_text(json.dumps({"providers": providers}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return len(providers)


if __name__ == "__main__":
    root = Path(__file__).resolve().parent.parent / "src/main/packs/java-modern"
    count = make_icons_font(root)
    print(f"Generated GameCraft custom emoji icons font ({count} icons).")
