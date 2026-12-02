"""Draw the source textures used by the Java and Pillow pack generators."""

import math
from pathlib import Path

from PIL import Image, ImageDraw

from generate_java_packs import draw_glyph, draw_table_frame

OUTPUT = Path(__file__).resolve().parents[1] / "src/main/reference-assets/roulette"
GOLD = (223, 179, 91)
CREAM = (255, 239, 200)
FELT = (18, 78, 63)
RED = (157, 39, 50)
BLACK = (40, 35, 48)
GREEN = (28, 119, 83)
RED_NUMBERS = {1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36}
WHEEL_ORDER = (0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23,
               10, 5, 24, 16, 33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26)


def pocket_color(number):
    return GREEN if number == 0 else RED if number in RED_NUMBERS else BLACK


def table():
    image = Image.new("RGBA", (256, 256))
    draw = ImageDraw.Draw(image)
    draw_table_frame(draw, 256, FELT)
    draw.ellipse((86, 17, 170, 101), fill=(11, 49, 38), outline=GOLD, width=2)
    draw_glyph(draw, "ROULETTE", 128, 59, 1, CREAM)
    draw_glyph(draw, "0", 128, 72, 1, GOLD)

    def cell(x, y, width, height, text, color=FELT):
        draw.rectangle((x, y, x + width, y + height), fill=color, outline=GOLD)
        draw_glyph(draw, text, x + width / 2, y + height / 2, 1, CREAM)

    cell(20, 104, 18, 57, "0", GREEN)
    for number in range(1, 37):
        column, row = divmod(number - 1, 3)
        cell(38 + 15 * column, 104 + 19 * (2 - row), 15, 19, str(number), pocket_color(number))
    for column in range(3):
        cell(218, 104 + 19 * (2 - column), 18, 19, "2:1")
        cell(38 + 60 * column, 161, 60, 23, f"{column + 1}ST 12" if column == 0 else ("2ND 12", "3RD 12")[column - 1])
    for index, (label, fill) in enumerate(zip(("1-18", "EVEN", "RED", "BLACK", "ODD", "19-36"),
                                             (FELT, FELT, RED, BLACK, FELT, FELT))):
        cell(38 + index * 30, 184, 30, 23, label, fill)
    for chip in range(8):
        x = 20 + chip * 17
        draw.ellipse((x + 1, 216, x + 15, 232), outline=GOLD)
    cell(164, 213, 30, 23, "UNDO")
    cell(198, 213, 38, 23, "LOCK", GREEN)
    image.save(OUTPUT / "table-roulette.png")


def wheel():
    image = Image.new("RGBA", (256, 256))
    draw = ImageDraw.Draw(image)
    draw.ellipse((5, 5, 250, 250), fill=(64, 29, 26), outline=GOLD, width=5)
    draw.ellipse((13, 13, 242, 242), fill=(96, 51, 32), outline=(134, 80, 46), width=4)
    half = 180 / len(WHEEL_ORDER)
    for index, number in enumerate(WHEEL_ORDER):
        degrees = index * 2 * half
        draw.pieslice((22, 22, 234, 234), degrees - half, degrees + half,
                      fill=pocket_color(number), outline=(175, 126, 74))
    draw.ellipse((53, 53, 203, 203), fill=(52, 30, 31), outline=GOLD, width=3)
    draw.ellipse((69, 69, 187, 187), fill=(91, 49, 40), outline=(140, 86, 49), width=2)
    for index, number in enumerate(WHEEL_ORDER):
        angle = index * math.tau / len(WHEEL_ORDER)
        draw_glyph(draw, str(number), 128 + 93 * math.cos(angle), 128 + 93 * math.sin(angle), 1, CREAM)
    draw.ellipse((104, 104, 152, 152), fill=(162, 110, 54), outline=GOLD, width=3)
    draw.ellipse((116, 116, 140, 140), fill=GOLD, outline=CREAM, width=2)
    image.save(OUTPUT / "roulette-wheel.png")


def chair_and_ball():
    chair = Image.new("RGBA", (128, 128), (16, 64, 55))
    draw = ImageDraw.Draw(chair)
    draw.rounded_rectangle((9, 9, 118, 118), radius=15, fill=FELT, outline=GOLD, width=3)
    draw.rounded_rectangle((17, 17, 110, 110), radius=11, outline=(41, 107, 85), width=2)
    draw_glyph(draw, "0", 64, 64, 6, GOLD)
    chair.save(OUTPUT / "chair-roulette.png")

    ball = Image.new("RGBA", (128, 128))
    draw = ImageDraw.Draw(ball)
    draw.ellipse((7, 7, 120, 120), fill=(210, 196, 155), outline=(91, 72, 54), width=5)
    draw.ellipse((16, 13, 101, 101), fill=CREAM)
    draw.ellipse((25, 25, 59, 56), fill=(255, 255, 244))
    ball.save(OUTPUT / "roulette-ball.png")


if __name__ == "__main__":
    OUTPUT.mkdir(parents=True, exist_ok=True)
    table()
    wheel()
    chair_and_ball()
