"""Recreate the original, text-free Google Play icon and feature graphic with Pillow."""
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1] / "fastlane/metadata/android/en-US/images"
SCALE = 3
PAPER = "#F4F3EF"
INK = "#141415"


def registration_mark(canvas, x, y, size):
    """Paint two offset impressions of the letter P on an opaque paper square."""
    factor = size / 108
    for offset, color in [(2, "#F44E2C"), (0, INK)]:
        mask = Image.new("L", canvas.size)
        draw = ImageDraw.Draw(mask)

        def box(a, b, c, d):
            return tuple(round(v) for v in (
                x + (a + offset) * factor, y + (b + offset) * factor,
                x + (c + offset) * factor, y + (d + offset) * factor))

        draw.rectangle(box(32, 23, 47, 85), fill=255)
        draw.rectangle(box(39, 23, 60, 63), fill=255)
        draw.ellipse(box(40, 23, 80, 63), fill=255)
        draw.rectangle(box(47, 36, 59, 50), fill=0)
        draw.ellipse(box(52, 36, 66, 50), fill=0)
        canvas.paste(color, (0, 0), mask)


def print_study(kind, width, height):
    palette = [("#F5DCC0", "#D14B37"), ("#204F94", "#E9DCC1"), ("#54374C", "#DB886C")]
    bg, fg = palette[kind]
    image = Image.new("RGB", (width, height), bg)
    draw = ImageDraw.Draw(image)

    def points(coords):
        return [(int(x * width), int(y * height)) for x, y in coords]

    if kind == 0:
        diameter = int(width * .46)
        left, top = int(width * .39), int(height * .12)
        draw.ellipse((left, top, left + diameter, top + diameter), fill=fg)
        for ridge, color in [
            ([(-.1, .77), (.24, .42), (.63, .68), (1.05, .38)], "#7D768C"),
            ([(-.1, .99), (.35, .60), (.72, .84), (1.1, .57)], "#494965"),
            ([(-.1, 1.1), (.42, .78), (.61, .87), (1.1, .67)], "#292A41")
        ]:
            draw.polygon(points(ridge + [(1.1, 1.1), (-.1, 1.1)]), fill=color)
    elif kind == 1:
        cx, cy = .74 * width, .29 * height
        for radius in range(int(width * .065), int(height * 1.8), max(1, int(width * .062))):
            draw.ellipse((cx-radius, cy-radius, cx+radius, cy+radius),
                         outline=fg, width=max(2, int(width * .012)))
    else:
        for index in range(5):
            left = int((-.52 + index * .38) * width)
            top = int((.02 + index * .10) * height)
            diameter = int(.82 * width)
            draw.rounded_rectangle((left, top, left + diameter, height + diameter),
                                   radius=diameter // 2, fill=fg)
            gap = int(.1 * width)
            draw.rounded_rectangle((left+gap, top+gap, left+diameter-gap, height+diameter),
                                   radius=(diameter-2*gap)//2, fill=bg)
    return image


def render():
    ROOT.mkdir(parents=True, exist_ok=True)
    icon = Image.new("RGB", (512*SCALE, 512*SCALE), PAPER)
    registration_mark(icon, 0, 0, icon.width)
    icon.resize((512, 512), Image.Resampling.LANCZOS).convert("RGBA").save(ROOT / "icon.png")
    banner = Image.new("RGB", (1024*SCALE, 500*SCALE), PAPER)
    registration_mark(banner, 28*SCALE, 86*SCALE, 308*SCALE)
    for kind, x, y, w, h in [
        (0, 365, 72, 259, 351), (1, 634, 50, 270, 193), (2, 634, 253, 270, 195)
    ]:
        banner.paste(print_study(kind, w*SCALE, h*SCALE), (x*SCALE, y*SCALE))
    banner.resize((1024, 500), Image.Resampling.LANCZOS).save(ROOT / "featureGraphic.png")


if __name__ == "__main__":
    render()
