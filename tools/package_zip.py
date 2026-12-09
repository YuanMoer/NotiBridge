"""把工程打包成 NotiBridge-source.zip。

注意：不能用 `".git" in dirpath` 这种子串判断来排除 Git 目录，
否则 `.github` 会被一起过滤掉（这个坑真实踩过一次）。
这里按路径分量精确比较。

用法：python tools/package_zip.py
"""
import os
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_NAME = "NotiBridge-source.zip"

# 只在顶层排除的目录（解压产生的副本）
SKIP_TOP = {"NotiBridge-source"}
# 任何层级都排除的目录名
SKIP_ANY = {".git", "build", "outputs", "logs"}


def main():
    out = os.path.join(ROOT, OUT_NAME)
    if os.path.exists(out):
        os.remove(out)

    count = 0
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        for dirpath, dirnames, filenames in os.walk(ROOT):
            parts = os.path.relpath(dirpath, ROOT).split(os.sep)
            if parts[0] == ".":
                parts = []

            # 原地修剪，避免走进不需要的目录
            dirnames[:] = [
                d for d in dirnames
                if d not in SKIP_ANY
                and not (not parts and d in SKIP_TOP)
            ]

            for name in filenames:
                if name == OUT_NAME or name.endswith(".apk"):
                    continue
                full = os.path.join(dirpath, name)
                z.write(full, os.path.relpath(full, ROOT))
                count += 1

    names = zipfile.ZipFile(out).namelist()
    has_workflow = ".github/workflows/build-apk.yml" in names
    print("文件数:", count)
    print("大小:", os.path.getsize(out), "B")
    print("含 .github/workflows/build-apk.yml:", has_workflow)
    return 0 if has_workflow else 1


if __name__ == "__main__":
    sys.exit(main())
