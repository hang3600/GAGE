#!/usr/bin/env python3
"""Pass 3: slash-form path residue, re-add excluded README.md files, root README rebrand."""
import os
import re
import shutil

MIKA = "/Users/Titansong/Documents/Trae-CN/temp_20261105_01/Mika"
GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"

TEXT_EXT = {".kt", ".java", ".aidl", ".xml", ".kts", ".toml", ".properties", ".md",
            ".json", ".js", ".c", ".h", ".txt", ".html", ".sh", ".yml"}
EXCLUDE_DIRS = {"build", ".git", ".gradle", ".mimosa", ".idea"}

RULES = [
    ("com/wangzan101/gage/core", "com/gage/core"),
    ("com/wangzan101/gage", "com/gage/assistant"),
    ("com.wangzan101.gage.core", "com.gage.core"),
    ("com.wangzan101.gage", "com.gage.assistant"),
    (re.compile(r"\bMika([A-Za-z0-9_]*)"), r"Gage\1"),
    (re.compile(r"\bmika([a-z0-9_]*)"), r"gage\1"),
    (re.compile(r"\bGage\b"), "GAGE"),
]

# ---------- 1) slash-path 残留修复 ----------
touched = 0
for dirpath, dirnames, filenames in os.walk(GAGE):
    dirnames[:] = [d for d in dirnames if d not in EXCLUDE_DIRS]
    for fn in filenames:
        if os.path.splitext(fn)[1].lower() not in TEXT_EXT:
            continue
        p = os.path.join(dirpath, fn)
        if fn in {"LICENSE", "NOTICE"}:
            continue
        try:
            content = open(p, encoding="utf-8").read()
        except (UnicodeDecodeError, OSError):
            continue
        new = content
        for rule in RULES[:2]:
            new = new.replace(rule[0], rule[1])
        if new != content:
            open(p, "w", encoding="utf-8").write(new)
            touched += 1
print(f"[1] slash-path fixed in {touched} files")

# ---------- 2) 补回被排除的 README.md（非根目录） ----------
n = 0
for dirpath, dirnames, filenames in os.walk(MIKA):
    dirnames[:] = [d for d in dirnames if d not in EXCLUDE_DIRS]
    rel_dir = os.path.relpath(dirpath, MIKA)
    for fn in filenames:
        if fn != "README.md":
            continue
        rel = os.path.join(rel_dir, fn)
        if rel in ("README.md", "README.en.md"):
            continue  # 根 README 单独处理
        src = os.path.join(dirpath, fn)
        dst = os.path.join(GAGE, rel_dir, fn)
        content = open(src, encoding="utf-8").read()
        for rule in RULES:
            new = rule[1] if isinstance(rule[1], str) else rule[0]
            content = content.replace(rule[0], rule[1]) if isinstance(rule[0], str) else rule[0].sub(rule[1], content)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        open(dst, "w", encoding="utf-8").write(content)
        n += 1
print(f"[2] restored {n} non-root README.md files")

# ---------- 3) 根 README.md：Mika 版换牌 ----------
readme = open(os.path.join(MIKA, "README.md"), encoding="utf-8").read()
for rule in RULES:
    readme = readme.replace(rule[0], rule[1]) if isinstance(rule[0], str) else rule[0].sub(rule[1], readme)
open(os.path.join(GAGE, "README.md"), "w", encoding="utf-8").write(readme)
print("[3] root README.md rebranded from Mika's")

# ---------- 4) 终检 ----------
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
        if "wangzan101" in content and "wangzan101/GAGE" not in content:
            left.append(os.path.relpath(p, GAGE))
print(f"[4] files with non-URL wangzan101 refs: {len(left)}")
for p in left[:10]:
    print("   ", p)
print("DONE")
