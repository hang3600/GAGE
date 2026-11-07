#!/usr/bin/env python3
"""Pass 5: replace ALL remaining author references. guoge/GAGE everywhere; keep LICENSE/NOTICE legal attribution."""
import os

GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"
TEXT_EXT = {".kt", ".java", ".aidl", ".xml", ".kts", ".toml", ".properties", ".md",
            ".json", ".js", ".c", ".h", ".txt", ".html", ".sh", ".yml", ".yaml"}
EXCLUDE_DIRS = {"build", ".git", ".gradle", ".mimosa"}
SKIP_FILES = {"LICENSE", "NOTICE"}  # 上游法律归属必须保留

REPL = [
    ("wangzan101/GAGE", "guoge/GAGE"),
    ("x.com/wangzan101", "x.com/guoge"),
    ("@wangzan101", "@guoge"),
    ("com.wangzan101.gage.", "com.gage.assistant."),  # eval README 里的旧测试类路径
    ("Wang Zan", "郭哥"),
    ("王贊", "郭哥"),
    ("王赞", "郭哥"),
]

touched = 0
for dirpath, dirnames, filenames in os.walk(GAGE):
    dirnames[:] = [d for d in dirnames if d not in EXCLUDE_DIRS]
    for fn in filenames:
        if os.path.splitext(fn)[1].lower() not in TEXT_EXT:
            continue
        if fn in SKIP_FILES:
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
print(f"[pass5] {touched} files rewritten")

# 终检
left = []
for dirpath, dirnames, filenames in os.walk(GAGE):
    if any(x in dirpath for x in ("/.git/", "/build/")):
        continue
    for fn in filenames:
        if os.path.splitext(fn)[1].lower() not in TEXT_EXT:
            continue
        if fn in SKIP_FILES:
            continue
        p = os.path.join(dirpath, fn)
        try:
            content = open(p, encoding="utf-8").read()
        except (UnicodeDecodeError, OSError):
            continue
        for kw in ("wangzan101", "Wang Zan", "王赞", "王贊"):
            if kw in content:
                left.append(f"{os.path.relpath(p, GAGE)} [{kw}]")
print(f"残留: {len(left)}")
for l in left[:10]:
    print("   ", l)
print("DONE")
