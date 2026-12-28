"""绘制考勤统计应用图标母版（1024x1024 RGBA）。

设计语言与界面品牌色一致：青绿渐变圆角底板、白色日历、
指向 09:00 的时钟与右下角“已核对”对勾徽标。
以 4 倍超采样绘制后降采样，保证小尺寸边缘平滑。

用法：
    python scripts/generate_app_icon.py 输出.png
"""
from __future__ import annotations

import argparse
import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

SIZE = 1024
SCALE = 4
CANVAS = SIZE * SCALE

# 品牌色板：与 styles.css 的青绿主色保持一致。
BG_TOP = (16, 61, 56)
BG_BOTTOM = (52, 138, 122)
CALENDAR_WHITE = (251, 253, 253)
BAND = (215, 236, 231)
RING = (26, 88, 79)
CLOCK = (21, 80, 72)
BADGE = (47, 158, 110)
WHITE = (255, 255, 255)


def s(value: float) -> float:
    """把 1024 设计坐标换算到超采样画布。"""
    return value * SCALE


def rounded_mask(radius: float) -> Image.Image:
    """生成圆角方形 alpha 蒙版。"""
    mask = Image.new("L", (CANVAS, CANVAS), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, CANVAS - 1, CANVAS - 1], radius=s(radius), fill=255)
    return mask


def diagonal_gradient() -> Image.Image:
    """小尺寸逐像素渐变后放大，避免大画布逐像素开销。"""
    small = 256
    gradient = Image.new("RGB", (small, small))
    pixels = gradient.load()
    for y in range(small):
        for x in range(small):
            t = (x + y) / (2 * (small - 1))
            pixels[x, y] = tuple(round(a + (b - a) * t) for a, b in zip(BG_TOP, BG_BOTTOM))
    return gradient.resize((CANVAS, CANVAS), Image.BILINEAR)


def capsule(draw: ImageDraw.ImageDraw, x1: float, y1: float, x2: float, y2: float, width: float, fill) -> None:
    """绘制圆头线段，用于指针与对勾。"""
    draw.line([s(x1), s(y1), s(x2), s(y2)], fill=fill, width=int(s(width)))
    radius = s(width) / 2
    for x, y in ((x1, y1), (x2, y2)):
        draw.ellipse([s(x) - radius, s(y) - radius, s(x) + radius, s(y) + radius], fill=fill)


def build_icon() -> Image.Image:
    """按图层顺序合成完整图标。"""
    icon = diagonal_gradient().convert("RGBA")

    # 顶部柔光，增加质感但不影响小尺寸识别。
    gloss = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    ImageDraw.Draw(gloss).ellipse([s(-260), s(-480), s(900), s(360)], fill=(255, 255, 255, 22))
    icon.alpha_composite(gloss.filter(ImageFilter.GaussianBlur(s(60))))

    layer = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)

    # 日历投影。
    shadow = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle(
        [s(208), s(286), s(816), s(862)], radius=s(64), fill=(5, 28, 25, 120))
    layer.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(s(14))))

    # 日历主体与浅色表头。
    draw.rounded_rectangle([s(208), s(262), s(816), s(838)], radius=s(64), fill=CALENDAR_WHITE)
    draw.rounded_rectangle([s(208), s(262), s(816), s(410)], radius=s(64), fill=BAND)
    draw.rectangle([s(208), s(346), s(816), s(410)], fill=BAND)

    # 装订环。
    for cx in (372, 652):
        draw.rounded_rectangle([s(cx - 30), s(196), s(cx + 30), s(352)], radius=s(30), fill=RING)

    # 时钟：09:00，呼应默认上班时间。
    cx, cy, radius = 512, 610, 168
    draw.ellipse([s(cx - radius), s(cy - radius), s(cx + radius), s(cy + radius)], fill=CLOCK)
    capsule(draw, cx, cy, cx, cy - 118, 36, WHITE)
    capsule(draw, cx, cy, cx - 92, cy, 36, WHITE)
    draw.ellipse([s(cx - 30), s(cy - 30), s(cx + 30), s(cy + 30)], fill=WHITE)

    # “已核对”徽标：白描边绿色圆底加对勾。
    bx, by = 798, 806
    badge_shadow = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    ImageDraw.Draw(badge_shadow).ellipse(
        [s(bx - 160), s(by - 146), s(bx + 160), s(by + 174)], fill=(5, 28, 25, 110))
    layer.alpha_composite(badge_shadow.filter(ImageFilter.GaussianBlur(s(12))))
    draw.ellipse([s(bx - 160), s(by - 160), s(bx + 160), s(by + 160)], fill=WHITE)
    draw.ellipse([s(bx - 138), s(by - 138), s(bx + 138), s(by + 138)], fill=BADGE)
    capsule(draw, bx - 62, by + 4, bx - 14, by + 52, 40, WHITE)
    capsule(draw, bx - 14, by + 52, bx + 70, by - 44, 40, WHITE)

    icon.alpha_composite(layer)
    icon.putalpha(rounded_mask(232))
    return icon.resize((SIZE, SIZE), Image.LANCZOS)


def main() -> int:
    parser = argparse.ArgumentParser(description="生成考勤统计应用图标母版")
    parser.add_argument("output", type=Path, help="输出 PNG 路径（1024x1024）")
    args = parser.parse_args()
    icon = build_icon()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    icon.save(args.output)
    print(f"图标母版已生成：{args.output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
