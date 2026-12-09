"""生成 App 图标与通知栏小图标（纯 Pillow 绘制，不依赖外部素材）。

用法（在工程根目录）：
    python tools/make_icons.py
"""
import os

from PIL import Image, ImageDraw

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(BASE, "app", "src", "main", "res")

MASTER = 1024


def gradient_background(size):
    """蓝 -> 青绿 的对角渐变。"""
    img = Image.new("RGB", (size, size))
    draw = ImageDraw.Draw(img)
    c1 = (47, 107, 255)
    c2 = (22, 198, 168)
    for y in range(size):
        t = y / float(size - 1)
        r = int(c1[0] + (c2[0] - c1[0]) * t)
        g = int(c1[1] + (c2[1] - c1[1]) * t)
        b = int(c1[2] + (c2[2] - c1[2]) * t)
        draw.line([(0, y), (size, y)], fill=(r, g, b))
    return img


def draw_bell(draw, color, scale=1.0, offset=(0, 0), width=None):
    """在 1024 坐标系里画一个铃铛。"""
    ox, oy = offset

    def t(v):
        return (ox + v * scale, oy + v * scale)

    dome = (t(306)[0], t(286)[1], t(718)[0], t(724)[1])
    body = (t(306)[0], t(470)[1], t(718)[0], t(686)[1])
    base = (t(236)[0], t(660)[1], t(788)[0], t(768)[1])
    clapper = (t(458)[0], t(776)[1], t(566)[0], t(884)[1])

    draw.ellipse(dome, fill=color)
    draw.rectangle(body, fill=color)
    draw.rounded_rectangle(base, radius=int(46 * scale), fill=color)
    draw.ellipse(clapper, fill=color)


def make_launcher(size):
    canvas = Image.new("RGBA", (MASTER, MASTER), (0, 0, 0, 0))
    mask = Image.new("L", (MASTER, MASTER), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, MASTER - 1, MASTER - 1], radius=int(MASTER * 0.23), fill=255
    )
    canvas.paste(gradient_background(MASTER), (0, 0), mask)

    bell = Image.new("RGBA", (MASTER, MASTER), (0, 0, 0, 0))
    draw_bell(ImageDraw.Draw(bell), (255, 255, 255, 255), scale=0.74, offset=(133, 79))
    canvas = Image.alpha_composite(canvas, bell)
    return canvas.resize((size, size), Image.LANCZOS)


def make_small_icon(size):
    """通知栏小图标：只有白色剪影 + 透明背景。"""
    canvas = Image.new("RGBA", (MASTER, MASTER), (0, 0, 0, 0))
    draw_bell(ImageDraw.Draw(canvas), (255, 255, 255, 255), scale=0.78, offset=(56, 60))
    return canvas.resize((size, size), Image.LANCZOS)


def main():
    launcher = {
        "mipmap-mdpi": 48,
        "mipmap-hdpi": 72,
        "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 144,
        "mipmap-xxxhdpi": 192,
    }
    small = {
        "drawable-mdpi": 24,
        "drawable-hdpi": 36,
        "drawable-xhdpi": 48,
        "drawable-xxhdpi": 72,
        "drawable-xxxhdpi": 96,
    }

    for folder, size in launcher.items():
        target = os.path.join(RES, folder)
        os.makedirs(target, exist_ok=True)
        make_launcher(size).save(os.path.join(target, "ic_launcher.png"), "PNG")

    for folder, size in small.items():
        target = os.path.join(RES, folder)
        os.makedirs(target, exist_ok=True)
        make_small_icon(size).save(os.path.join(target, "ic_stat_notify.png"), "PNG")

    print("图标已生成:", len(launcher) + len(small), "个文件")


if __name__ == "__main__":
    main()
