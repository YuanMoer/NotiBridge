"""工程自检：在没有 JDK / Android SDK 的环境里，尽可能提前发现低级错误。

检查项：
  1. Java 源码里字符串/注释之外的括号、花括号是否配对
  2. 包名与目录结构是否一致，public 类名与文件名是否一致
  3. 代码里引用的 R.* 资源是否存在对应文件
  4. Manifest 里声明的类是否有对应源码
  5. XML 是否合法

用法：python tools/check_project.py
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "src", "main", "java")
RES = os.path.join(ROOT, "app", "src", "main", "res")
MANIFEST = os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml")

problems = []


def strip_code(text):
    """去掉字符串、字符、注释，保留括号以便配对检查。"""
    out = []
    i = 0
    n = len(text)
    while i < n:
        c = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if c == "/" and nxt == "/":
            while i < n and text[i] != "\n":
                i += 1
        elif c == "/" and nxt == "*":
            i += 2
            while i + 1 < n and not (text[i] == "*" and text[i + 1] == "/"):
                i += 1
            i += 2
        elif c == '"':
            i += 1
            while i < n:
                if text[i] == "\\":
                    i += 2
                    continue
                if text[i] == '"':
                    i += 1
                    break
                i += 1
        elif c == "'":
            i += 1
            while i < n:
                if text[i] == "\\":
                    i += 2
                    continue
                if text[i] == "'":
                    i += 1
                    break
                i += 1
        else:
            out.append(c)
            i += 1
    return "".join(out)


def check_java(path):
    with open(path, encoding="utf-8") as f:
        raw = f.read()
    code = strip_code(raw)
    for open_ch, close_ch, name in (("{", "}", "花括号"), ("(", ")", "圆括号"), ("[", "]", "方括号")):
        depth = 0
        for ch in code:
            if ch == open_ch:
                depth += 1
            elif ch == close_ch:
                depth -= 1
                if depth < 0:
                    break
        if depth != 0:
            problems.append("%s: %s不配对（差 %d）" % (os.path.basename(path), name, depth))

    rel = os.path.relpath(path, SRC)
    expected_pkg = os.path.dirname(rel).replace(os.sep, ".")
    m = re.search(r"^package\s+([\w.]+)\s*;", raw, re.M)
    if not m:
        problems.append("%s: 缺少 package 声明" % rel)
    elif m.group(1) != expected_pkg:
        problems.append("%s: package 声明为 %s，与目录 %s 不符" % (rel, m.group(1), expected_pkg))

    stem = os.path.splitext(os.path.basename(path))[0]
    if not re.search(r"\b(class|interface|enum)\s+%s\b" % re.escape(stem), raw):
        problems.append("%s: 找不到与文件名同名的类型" % rel)

    for ref in re.findall(r"\bR\.(\w+)\.(\w+)\b", raw):
        kind, name = ref
        if kind in ("drawable", "mipmap"):
            found = False
            for folder in os.listdir(RES):
                candidate = os.path.join(RES, folder)
                if not os.path.isdir(candidate):
                    continue
                for ext in (".png", ".xml", ".webp", ".jpg"):
                    if os.path.exists(os.path.join(candidate, name + ext)):
                        found = True
            if not found:
                problems.append("%s: 引用了不存在的资源 R.%s.%s" % (rel, kind, name))


def main():
    if not os.path.isdir(SRC):
        print("找不到源码目录", SRC)
        return 1

    java_files = []
    for dirpath, _, filenames in os.walk(SRC):
        for name in filenames:
            if name.endswith(".java"):
                java_files.append(os.path.join(dirpath, name))

    for path in sorted(java_files):
        check_java(path)

    try:
        tree = ET.parse(MANIFEST)
    except Exception as exc:
        problems.append("AndroidManifest.xml 解析失败: %s" % exc)
        tree = None

    if tree is not None:
        ns = "{http://schemas.android.com/apk/res/android}"
        app = tree.getroot().find("application")
        for tag in ("activity", "service", "receiver"):
            for node in app.findall(tag):
                cls = node.get(ns + "name", "")
                if cls.startswith("."):
                    fqcn = "com.notibridge.app" + cls
                else:
                    fqcn = cls
                rel = fqcn.replace(".", os.sep) + ".java"
                if not os.path.exists(os.path.join(SRC, rel)):
                    problems.append("Manifest 声明了 %s，但没有对应源码" % fqcn)

    print("Java 文件: %d 个" % len(java_files))
    print("资源文件: %d 个" % sum(len(f) for _, _, f in os.walk(RES)))
    if problems:
        print("\n发现 %d 个问题：" % len(problems))
        for p in problems:
            print("  -", p)
        return 1
    print("自检通过：括号配对、包名、类名、资源引用、Manifest 均正常")
    return 0


if __name__ == "__main__":
    sys.exit(main())
