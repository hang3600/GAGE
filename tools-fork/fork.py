#!/usr/bin/env python3
"""
Fork Mika (Apache-2.0, wangzan101/Mika) into GAGE:
copy the source tree, rename packages/identifiers/brand, keep attribution.

Rules:
1. Copy all files except build outputs, VCS dirs, Mika's README/NOTICE/LICENSE/local.properties.
2. Remove GAGE v0.1 sources first (history preserved in git).
3. Text transforms, in order:
   a. com.wangzan101.mika.core -> com.gage.core
   b. com.wangzan101.mika      -> com.gage.assistant
   c. com.wangzan101           -> com.gage
   d. \bMika([A-Za-z0-9_]*) -> Gage\1      (MikaTheme->GageTheme, Mika->Gage)
   e. \bmika([a-z0-9_]*)    -> gage\1      (mikarun->gagerun, mika:helper->gage:helper)
   f. \bGage\b -> GAGE                      (standalone word only; identifiers like GageTheme untouched)
   g. \bGAGE\b -> GAGE                      (no-op, keeps intent clear)
4. File/dir renames for names containing Mika/mika/wangzan101.
5. Attribution fix-backs: mikarun.c copyright keeps "Mika authors".
"""
import os
import re
import shutil

MIKA = "/Users/Titansong/Documents/Trae-CN/temp_20261105_01/Mika"
GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"

TEXT_EXT = {
    ".kt", ".java", ".aidl", ".xml", ".kts", ".gradle", ".gradle.kts", ".toml",
    ".properties", ".md", ".json", ".js", ".c", ".h", ".txt", ".html", ".pro",
    ".sh", ".yml", ".yaml", ".csv", ".css", ".cfg", ".version",
}
EXCLUDE_DIRS = {"build", ".git", ".gradle", ".mimosa", ".idea", ".creator", ".v2c", ".kotlin"}
EXCLUDE_FILES = {"README.md", "README.en.md", "NOTICE", "LICENSE", "local.properties", ".gitignore", "DS_Store"}


def iter_source_files(root):
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in EXCLUDE_DIRS]
        for fn in filenames:
            if fn in EXCLUDE_FILES:
                continue
            yield os.path.join(dirpath, fn)


def is_text(path):
    return os.path.splitext(path)[1].lower() in TEXT_EXT


# ---------- 0) clear GAGE v0.1 sources ----------
for rel in ["app/src", "core/src", "app/build", "core/build", "app/.cxx",
            "gradle/libs.versions.toml", "settings.gradle.kts", "build.gradle.kts",
            "gradle.properties"]:
    p = os.path.join(GAGE, rel)
    if os.path.isdir(p):
        shutil.rmtree(p)
    elif os.path.exists(p):
        os.remove(p)
print("[0] v0.1 sources cleared")

# ---------- 1) copy Mika tree ----------
n = 0
for src in iter_source_files(MIKA):
    rel = os.path.relpath(src, MIKA)
    dst = os.path.join(GAGE, rel)
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    shutil.copy2(src, dst)
    n += 1
print(f"[1] copied {n} files")

# ---------- 2) text transforms ----------
RULES = [
    ("com.wangzan101.mika.core", "com.gage.core"),
    ("com.wangzan101.mika", "com.gage.assistant"),
    ("com.wangzan101", "com.gage"),
    (re.compile(r"\bMika([A-Za-z0-9_]*)"), r"Gage\1"),
    (re.compile(r"\bmika([a-z0-9_]*)"), r"gage\1"),
    (re.compile(r"\bGage\b"), "GAGE"),
    (re.compile(r"\bGAGE\b"), "GAGE"),
]
touched = 0
for path in iter_source_files(GAGE):
    if not is_text(path):
        continue
    try:
        with open(path, "r", encoding="utf-8") as f:
            content = f.read()
    except (UnicodeDecodeError, OSError):
        continue
    new = content
    for rule in RULES:
        new = new.replace(rule[0], rule[1]) if isinstance(rule[0], str) else rule[0].sub(rule[1], new)
    if new != content:
        with open(path, "w", encoding="utf-8") as f:
            f.write(new)
        touched += 1
print(f"[2] text rewritten in {touched} files")

# ---------- 3) path renames (dirs containing wangzan101 / files containing Mika|mika) ----------
renamed_dirs = 0
for dirpath, dirnames, filenames in os.walk(GAGE):
    for d in list(dirnames):
        if "wangzan101" in d or "mika" in d or "Mika" in d:
            src = os.path.join(dirpath, d)
            new_name = (d.replace("wangzan101", "gage")
                          .replace("mika/core", "core")
                          .replace("mika", "gage")
                          .replace("Mika", "Gage"))
            # 特例：kotlin 源码根 com/wangzan101/mika/core -> com/gage/core
            if d == "mika":
                parent = os.path.basename(dirpath)
                new_name = "assistant" if parent in {"java", "aidl", "assets"} and "app" in src else "gage"
            dst = os.path.join(dirpath, new_name)
            if not os.path.exists(dst):
                os.rename(src, dst)
                renamed_dirs += 1
print(f"[3a] renamed {renamed_dirs} dirs")

renamed_files = 0
for dirpath, _, filenames in os.walk(GAGE):
    for fn in filenames:
        if ("Mika" in fn or "mika" in fn) and not fn.startswith("libproot"):
            src = os.path.join(dirpath, fn)
            new_name = fn.replace("Mika", "Gage").replace("mika", "gage")
            dst = os.path.join(dirpath, new_name)
            if not os.path.exists(dst):
                os.rename(src, dst)
                renamed_files += 1
print(f"[3b] renamed {renamed_files} files")

# ---------- 4) attribution fix-backs ----------
c_file = None
for cand in [
    os.path.join(GAGE, "app/src/main/cpp/gagerun/gagerun.c"),
    os.path.join(GAGE, "app/src/main/cpp/mikarun/mikarun.c"),
]:
    if os.path.exists(cand):
        c_file = cand
        break
if c_file:
    with open(c_file, "r", encoding="utf-8") as f:
        content = f.read()
    content = content.replace(
        "Copyright (c) 2026 GAGE authors",
        "Copyright (c) 2026 Mika authors (derived for GAGE, Apache-2.0)",
    )
    with open(c_file, "w", encoding="utf-8") as f:
        f.write(content)
    print("[4] mikarun copyright attribution restored")

# ---------- 5) sanity report ----------
leftover = []
for path in iter_source_files(GAGE):
    if not is_text(path):
        continue
    try:
        with open(path, "r", encoding="utf-8") as f:
            content = f.read()
    except (UnicodeDecodeError, OSError):
        continue
    if "com.wangzan101" in content:
        leftover.append(os.path.relpath(path, GAGE))
print(f"[5] files still referencing com.wangzan101: {len(leftover)}")
for p in leftover[:10]:
    print("   ", p)
print("DONE")
