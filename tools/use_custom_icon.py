"""用一张自定义原图生成全套桌面图标。

会按安卓五种密度导出 mipmap-*/ic_launcher.png，并做圆角裁切，
这样在不做遮罩的启动器上也能像个图标，而不是一张方照片。

注意：通知栏小图标（ic_stat_notify）不在这里改 —— 它必须是纯白剪影，
彩色插画导进去在状态栏会糊成一团黑块。

用法：
    # 默认：裁到头部（小尺寸下更认得出）
    python tools/use_custom_icon.py

    # 用整幅图
    python tools/use_custom_icon.py --full

    # 自定义裁剪框 x1,y1,x2,y2
    python tools/use_custom_icon.py --crop 210,330,730,850
"""
import os
import sys

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
DEFAULT_SRC = os.path.join(ROOT, "tools", "icon-source.jpg")

# 原图 850x850 里角色头部的位置，裁成正方形后当图标用
DEFAULT_CROP = (210, 330, 730, 850)

SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}

ROUND_RATIO = 0.22


def parse_args():
    src = DEFAULT_SRC
    crop = DEFAULT_CROP
    args = sys.argv[1:]
    i = 0
    while i < len(args):
        arg = args[i]
        if arg == "--full":
            crop = None
        elif arg == "--crop":
            i += 1
            crop = tuple(int(v) for v in args[i].split(","))
        else:
            src = arg
        i += 1
    return src, crop


def to_square(img):
    """居中裁成正方形，避免原图不是 1:1 时被拉伸。"""
    side = min(img.size)
    left = (img.width - side) // 2
    top = (img.height - side) // 2
    return img.crop((left, top, left + side, top + side))


def with_rounded_corners(img, ratio=ROUND_RATIO):
    """在大尺寸上做圆角，再缩小，边缘更平滑。"""
    size = img.width
    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)
    radius = int(size * ratio)
    draw.rounded_rectangle([0, 0, size - 1, size - 1], radius=radius, fill=255)
    out = img.convert("RGBA")
    out.putalpha(mask)
    return out


def main():
    src, crop = parse_args()
    if not os.path.exists(src):
        print("找不到原图:", src)
        return 1

    source = Image.open(src)
    print("原图:", os.path.basename(src), source.size, source.mode)

    if crop:
        source = source.crop(crop)
        print("裁剪框:", crop, "->", source.size)

    square = to_square(source.convert("RGB"))
    master = square.resize((1024, 1024), Image.LANCZOS)
    icon = with_rounded_corners(master)

    for folder, size in SIZES.items():
        target = os.path.join(RES, folder)
        os.makedirs(target, exist_ok=True)
        icon.resize((size, size), Image.LANCZOS).save(
            os.path.join(target, "ic_launcher.png"), "PNG")
        print("  生成 %-26s %dx%d" % (folder + "/ic_launcher.png", size, size))

    print("完成。通知栏小图标保持不变（仍为白色铃铛）。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
