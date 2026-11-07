#!/usr/bin/env python3
"""Second rename pass: no-word-boundary Mika/mika compounds (IMikaShell, __mikaSettle, libmikarun...)."""
import os

GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"

TEXT_EXT = {
    ".kt", ".java", ".aidl", ".xml", ".kts", ".gradle", ".toml",
    ".properties", ".md", ".json", ".js", ".c", ".h", ".txt", ".html", ".pro",
    ".sh", ".yml", ".yaml", ".csv", ".css", ".cfg",
}
EXCLUDE_DIRS = {"build", ".git", ".gradle", ".mimosa", ".idea"}
# 版权归属与许可文件不动；cpp 的 gagerun.c 已修回归属
SKIP_FILES = {"LICENSE", "NOTICE", "README.md", "README.en.md", "gagerun.c"}


def iter_files(root):
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in EXCLUDE_DIRS]
        for fn in filenames:
            yield os.path.join(dirpath, fn)


touched = 0
for path in iter_files(GAGE):
    if os.path.splitext(path)[1].lower() not in TEXT_EXT:
        continue
    if os.path.basename(path) in SKIP_FILES:
        continue
    try:
        with open(path, "r", encoding="utf-8") as f:
            content = f.read()
    except (UnicodeDecodeError, OSError):
        continue
    new = content.replace("Mika", "Gage").replace("mika", "gage")
    if new != content:
        with open(path, "w", encoding="utf-8") as f:
            f.write(new)
        touched += 1
print(f"second pass: {touched} files rewritten")

# 终检：整个源码树不应再有任何 Mika/mika 字样（除归属文件）
left = 0
for path in iter_files(GAGE):
    if os.path.splitext(path)[1].lower() not in TEXT_EXT:
        continue
    if os.path.basename(path) in SKIP_FILES:
        continue
    try:
        with open(path, "r", encoding="utf-8") as f:
            content = f.read()
    except (UnicodeDecodeError, OSError):
        continue
    c = content.count("Mika") + content.count("mika")
    if c:
        left += 1
        if left <= 10:
            print("残留:", os.path.relpath(path, GAGE), c)
print("残留文件数:", left)
