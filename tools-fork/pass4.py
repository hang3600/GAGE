#!/usr/bin/env python3
"""Pass 4: leftover slash paths, escaped regex refs in architecture tests, social handle, translation fingerprints."""
import os
import re
import glob

GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"
TEXT_EXT = {".kt", ".java", ".aidl", ".xml", ".kts", ".toml", ".properties", ".md",
            ".json", ".js", ".c", ".h", ".txt", ".html", ".sh"}
EXCLUDE_DIRS = {"build", ".git", ".gradle"}

REPL = [
    # 斜杠路径（第二轮，覆盖 pass3 重拷的文件）
    ("com/wangzan101/gage/core", "com/gage/core"),
    ("com/wangzan101/gage", "com/gage/assistant"),
    # 架构测试里的转义正则
    ("com\\.wangzan101\\.gage\\.", "com\\.gage\\.(?:core|assistant)\\."),
    # 社交示例中性化
    ("Wang Zan (@wangzan101)", "@NASA"),
    ("(@wangzan101)", "(@NASA)"),
]

touched = 0
for dirpath, dirnames, filenames in os.walk(GAGE):
    dirnames[:] = [d for d in dirnames if d not in EXCLUDE_DIRS]
    for fn in filenames:
        if os.path.splitext(fn)[1].lower() not in TEXT_EXT:
            continue
        if fn in {"LICENSE", "NOTICE"}:
            continue
        p = os.path.join(dirpath, fn)
        try:
            content = open(p, encoding="utf-8").read()
        except (UnicodeDecodeError, OSError):
            continue
        new = content
        for a, b in REPL:
            new = new.replace(a, b)
        if new != content:
            open(p, "w", encoding="utf-8").write(new)
            touched += 1
            if "wangzan101" in new:
                pass
print(f"[1] {touched} files rewritten")

# 译文指纹更新
marker_old = re.compile(r"translated-from: README\.md @ [0-9a-f]+")
n = 0
for p in glob.glob(os.path.join(GAGE, "docs/readme/README.*.md")):
    content = open(p, encoding="utf-8").read()
    new = marker_old.sub("translated-from: README.md @ ade13d744e97", content)
    if new != content:
        open(p, "w", encoding="utf-8").write(new)
        n += 1
print(f"[2] {n} translation fingerprints updated")

# 终检
left = []
for dirpath, dirnames, filenames in os.walk(GAGE):
    if ".git" in dirpath.split(os.sep) or "/build/" in dirpath:
        continue
    for fn in filenames:
        if os.path.splitext(fn)[1].lower() not in TEXT_EXT:
            continue
        if fn in {"LICENSE", "NOTICE"}:
            continue
        p = os.path.join(dirpath, fn)
        try:
            content = open(p, encoding="utf-8").read()
        except (UnicodeDecodeError, OSError):
            continue
        for line_no, line in enumerate(content.splitlines(), 1):
            if "wangzan101" in line and "wangzan101/GAGE" not in line:
                left.append(f"{os.path.relpath(p, GAGE)}:{line_no}: {line.strip()[:90]}")
print(f"[3] 残留 wangzan101 行数: {len(left)}")
for l in left[:12]:
    print("   ", l)
print("DONE")
