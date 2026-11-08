#!/usr/bin/env python3
"""Sync corrective pass: fix gage/gage dirs, no-boundary compound rename, verify."""
import os
import shutil

GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"
TEXT_EXT = {".kt", ".java", ".aidl", ".xml", ".kts", ".toml", ".properties", ".md",
            ".json", ".js", ".c", ".h", ".txt", ".html", ".sh", ".yml"}
EXCLUDE_DIRS = {"build", ".git", ".gradle"}
SKIP_FILES = {"LICENSE", "NOTICE", "local.properties"}

# ---------- 1) 目录结构：com/gage/gage 归位 ----------
moves = []
# core: com/gage/gage/core/* -> com/gage/core/*
for sub in ["main", "test", "testFixtures", "chatgptCheck"]:
    for base in ["kotlin"]:
        src_root = os.path.join(GAGE, f"core/src/{sub}/{base}/com/gage/gage")
        if os.path.isdir(src_root):
            for child in os.listdir(src_root):
                src = os.path.join(src_root, child)
                if child == "core":
                    dst = os.path.join(GAGE, f"core/src/{sub}/{base}/com/gage/core")
                    if os.path.exists(dst):
                        for item in os.listdir(src):
                            shutil.move(os.path.join(src, item), os.path.join(dst, item))
                        os.rmdir(src)
                    else:
                        shutil.move(src, dst)
                else:
                    dst = os.path.join(GAGE, f"core/src/{sub}/{base}/com/gage/{child}")
                    if not os.path.exists(dst):
                        shutil.move(src, dst)
                moves.append(f"core/{sub}/{child}")
            if not os.listdir(src_root):
                os.rmdir(src_root)

# app: com/gage/gage/* -> com/gage/assistant/*
for base in ["main/java", "main/aidl", "test/java", "androidTest/java"]:
    src_root = os.path.join(GAGE, f"app/src/{base}/com/gage/gage")
    if os.path.isdir(src_root):
        dst_root = os.path.join(GAGE, f"app/src/{base}/com/gage/assistant")
        os.makedirs(dst_root, exist_ok=True)
        for child in os.listdir(src_root):
            src = os.path.join(src_root, child)
            dst = os.path.join(dst_root, child)
            if os.path.exists(dst):
                for item in os.listdir(src):
                    shutil.move(os.path.join(src, item), os.path.join(dst, item))
                os.rmdir(src)
            else:
                shutil.move(src, dst)
            moves.append(f"app/{base}/{child}")
        if not os.listdir(src_root):
            os.rmdir(src_root)
print("[1] 目录归位:", len(moves), "处")

# ---------- 2) 无边界复合词 ----------
def iter_text():
    for dirpath, dirnames, filenames in os.walk(GAGE):
        if "/.git/" in dirpath.replace("\\", "/") or "/build/" in dirpath.replace("\\", "/"):
            continue
        for fn in filenames:
            if os.path.splitext(fn)[1].lower() not in TEXT_EXT:
                continue
            if fn in SKIP_FILES:
                continue
            yield os.path.join(dirpath, fn)

touched = 0
for p in iter_text():
    try:
        content = open(p, encoding="utf-8").read()
    except (UnicodeDecodeError, OSError):
        continue
    new = content.replace("Mika", "Gage").replace("mika", "gage")
    if new != content:
        open(p, "w", encoding="utf-8").write(new)
        touched += 1
print(f"[2] 复合词替换 {touched} 个文件")

# ---------- 3) 终检：目录名 / 残留字样 ----------
bad = []
for dirpath, dirnames, filenames in os.walk(GAGE):
    if "/.git/" in dirpath.replace("\\", "/"):
        continue
    for d in dirnames:
        if "wangzan101" in d or "mika" in d.lower():
            bad.append("dir:" + os.path.relpath(os.path.join(dirpath, d), GAGE))
    for fn in filenames:
        if "mika" in fn.lower() and not fn.startswith("libproot"):
            bad.append("file:" + os.path.relpath(os.path.join(dirpath, fn), GAGE))
ref_bad = 0
for p in iter_text():
    try:
        content = open(p, encoding="utf-8").read()
    except (UnicodeDecodeError, OSError):
        continue
    if "com.wangzan101" in content or "com/wangzan101" in content:
        ref_bad += 1
        if ref_bad <= 5:
            print("残留引用:", os.path.relpath(p, GAGE))
print(f"[3] 目录/文件残留: {len(bad)} | 引用残留文件: {ref_bad}")
for b in bad[:5]:
    print("   ", b)
print("DONE")
