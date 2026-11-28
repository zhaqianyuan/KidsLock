# -*- coding: utf-8 -*-
"""生成电视端兼容的 PNG 图标和 banner（替换 vector drawable）。

用法：
    pip install pillow
    python scripts/gen_icons.py

输出：
    app/src/main/res/mipmap-*/ic_launcher.png
    app/src/main/res/mipmap-*/ic_launcher_round.png
    app/src/main/res/drawable-xhdpi/tv_banner.png
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"

# 深蓝主题色
BG_DARK = (13, 27, 42)      # #0D1B2A
BG_ICON = (27, 38, 59)      # #1B263B
WHITE   = (224, 225, 221)   # #E0E1DD
GREY    = (119, 141, 169)   # #778DA9
ACCENT  = (83, 133, 181)    # #5385B5

FONT_CANDIDATES = [
    r"C:/Windows/Fonts/msyh.ttc",
    "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
    "/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttc",
    "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc",
    "/System/Library/Fonts/PingFang.ttc",
]


def get_font(size):
    for path in FONT_CANDIDATES:
        try:
            return ImageFont.truetype(path, size)
        except Exception:
            continue
    return ImageFont.load_default()


def draw_lock(d, cx, cy, w, color=WHITE, bg=BG_ICON):
    """在 (cx,cy) 居中画一个锁，锁宽 w"""
    body_w = int(w * 0.6)
    body_h = int(w * 0.5)
    body_x = cx - body_w // 2
    body_y = cy - body_h // 4 + int(w * 0.05)
    # 锁环（上半圆，空心）
    shackle_r = int(body_w * 0.32)
    shackle_cx = cx
    shackle_cy = body_y
    arc_box = [shackle_cx - shackle_r, shackle_cy - shackle_r - int(w * 0.12),
               shackle_cx + shackle_r, shackle_cy + shackle_r - int(w * 0.12)]
    d.arc(arc_box, start=180, end=360, fill=color, width=max(2, int(w * 0.06)))
    # 锁体（实心方块）
    d.rounded_rectangle([body_x, body_y, body_x + body_w, body_y + body_h],
                        radius=max(2, int(w * 0.08)), fill=color)
    # 锁孔（背景色小圆）
    key_r = max(1, int(w * 0.06))
    d.ellipse([cx - key_r, body_y + int(body_h * 0.3),
               cx + key_r, body_y + int(body_h * 0.3) + key_r * 2], fill=bg)


def make_icon(size, path, round_shape=False):
    # 透明底 + 圆角/圆形背景：以前先在整张画布填底色再画同色圆角矩形，
    # 等于什么都没画，四角依旧不透明（复审 N-49）
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    box = [0, 0, size - 1, size - 1]
    if round_shape:
        d.ellipse(box, fill=BG_ICON)
    else:
        d.rounded_rectangle(box, radius=max(2, size // 6), fill=BG_ICON)
    # 锁
    draw_lock(d, size // 2, size // 2, size)
    img.save(path)
    print(f"  icon {size}x{size} -> {path}")


def make_banner(path):
    W, H = 320, 180
    img = Image.new("RGBA", (W, H), BG_DARK + (255,))
    d = ImageDraw.Draw(img)
    # 左侧锁图标区
    lock_cx, lock_cy = 70, H // 2
    draw_lock(d, lock_cx, lock_cy, 90, color=WHITE, bg=BG_DARK)
    # 右侧文字
    x0 = 140
    # 标题 "儿童锁屏"
    f1 = get_font(40)
    d.text((x0, 45), "儿童锁屏", font=f1, fill=WHITE)
    # 副标题
    f2 = get_font(20)
    d.text((x0, 95), "Kids TV Lock", font=f2, fill=GREY)
    d.text((x0, 122), "开机自启 · 定时锁屏 · 认字解锁", font=get_font(14), fill=GREY)
    img.save(path)
    print(f"  banner {W}x{H} -> {path}")


def main():
    # 1. 各密度 icon PNG
    icon_sizes = {
        "mipmap-mdpi": 48,
        "mipmap-hdpi": 72,
        "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 144,
        "mipmap-xxxhdpi": 192,
    }
    for d, s in icon_sizes.items():
        p = RES / d
        p.mkdir(parents=True, exist_ok=True)
        make_icon(s, p / "ic_launcher.png")
        # 也生成 ic_launcher_round（部分桌面用）
        make_icon(s, p / "ic_launcher_round.png", round_shape=True)

    # 2. banner PNG（电视端 Leanback 用，放 xhdpi）
    bdir = RES / "drawable-xhdpi"
    bdir.mkdir(parents=True, exist_ok=True)
    make_banner(bdir / "tv_banner.png")

    print("\n✅ 所有 PNG 生成完毕")


if __name__ == "__main__":
    main()
