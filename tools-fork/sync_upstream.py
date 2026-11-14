#!/usr/bin/env python3
"""
Sync GAGE with upstream Mika v0.1.40 — consolidated one-shot pipeline.
Incorporates every corrective pass learned from the v0.1.38 sync:
compound rename, gage/gage dir fix, slash paths, README re-copy,
author rebrand, real-repo URLs, version sync, local.properties guard.
"""
import os
import re
import shutil
import sys

SRC = "/tmp/mika-upstream"   # upstream clone (checked out at v0.1.40)
GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"

TEXT_EXT = {
    ".kt", ".java", ".aidl", ".xml", ".kts", ".gradle", ".toml",
    ".properties", ".md", ".json", ".js", ".c", ".h", ".txt", ".html", ".pro",
    ".sh", ".yml", ".yaml", ".csv", ".css", ".cfg", ".lock",
}
EXCLUDE_DIRS = {"build", ".git", ".gradle", ".mimosa", ".idea", ".creator", ".kotlin"}
SKIP_COPY = {"LICENSE", "NOTICE", "local.properties", "README.md", "README.en.md", ".gitignore", "DS_Store"}
KEEP_GAGE = {"LICENSE", "NOTICE", "local.properties"}

RULES = [
    # 包名：斜杠与点两种形态、mika 与中间产物两种形态
    ("com/wangzan101/gage/core", "com/gage/core"),
    ("com/wangzan101/gage", "com/gage/assistant"),
    ("com/wangzan101/mika/core", "com.gage.core".replace(".", "/")),
    ("com/wangzan101/mika", "com/gage/assistant"),
    ("com.wangzan101.mika.core", "com.gage.core"),
    ("com.wangzan101.mika", "com.gage.assistant"),
    ("com.wangzan101", "com.gage"),
    # 复合词与独立词：无边界覆盖 IMikaShell / libmikarun / MIKA_DISPLAY_ID
    (re.compile(r"\bMika([A-Za-z0-9_]*)"), r"Gage\1"),
    (re.compile(r"\bmika([a-z0-9_]*)"), r"gage\1"),
    ("Mika", "Gage"),
    ("mika", "gage"),
    ("MIKA", "GAGE"),
    (re.compile(r"\bGage\b"), "GAGE"),
    (re.compile(r"\bGAGE\b"), "GAGE"),
    # 仓库 URL 指向真实仓库
    ("wangzan101/GAGE", "hang3600/GAGE"),
    ("guoge/GAGE", "hang3600/GAGE"),
    ("x.com/wangzan101", "x.com/guoge"),
    ("@wangzan101", "@guoge"),
    # 作者
    ("Wang Zan", "郭哥"),
    ("王贊", "郭哥"),
    ("王赞", "郭哥"),
]

def transform(content):
    for r in RULES:
        content = content.replace(r[0], r[1]) if isinstance(r[0], str) else r[0].sub(r[1], content)
    return content

# ---------- 1) 清空现有源码树 ----------
for rel in ["app/src", "core/src", "docs", "tools", "eval", "licenses", ".github",
            "gradle/libs.versions.toml", "settings.gradle.kts", "build.gradle.kts",
            "gradle.properties", "gradlew", "gradlew.bat",
            "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties"]:
    p = os.path.join(GAGE, rel)
    if os.path.isdir(p):
        shutil.rmtree(p)
    elif os.path.exists(p):
        os.remove(p)
print("[0] 旧树已清")

# ---------- 2) 拷贝上游树 ----------
n = 0
for dirpath, dirnames, filenames in os.walk(SRC):
    dirnames[:] = [d for d in dirnames if d not in EXCLUDE_DIRS]
    for fn in filenames:
        if fn in SKIP_COPY:
            continue
        src = os.path.join(dirpath, fn)
        dst = os.path.join(GAGE, os.path.relpath(src, SRC))
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copy2(src, dst)
        n += 1
print(f"[1] 拷贝 {n} 个文件")

# ---------- 3) 文本换牌（排除 local.properties 防止 sdk.dir 误伤） ----------
touched = 0
for dirpath, dirnames, filenames in os.walk(GAGE):
    if "/.git/" in dirpath.replace("\\", "/"):
        continue
    for fn in filenames:
        if os.path.splitext(fn)[1].lower() not in TEXT_EXT:
            continue
        if fn in KEEP_GAGE:
            continue
        p = os.path.join(dirpath, fn)
        try:
            content = open(p, encoding="utf-8").read()
        except (UnicodeDecodeError, OSError):
            continue
        new = transform(content)
        if new != content:
            open(p, "w", encoding="utf-8").write(new)
            touched += 1
print(f"[2] 换牌 {touched} 个文件")

# ---------- 4) 路径重命名（不动点 + 深度优先 + gage/gage 归位） ----------
def scan_renames():
    out = []
    for dirpath, dirnames, filenames in os.walk(GAGE):
        if "/.git/" in dirpath.replace("\\", "/"):
            continue
        for d in dirnames:
            if "wangzan101" in d or "mika" in d.lower():
                out.append(("dir", os.path.join(dirpath, d),
                            d.replace("wangzan101", "gage").replace("mika", "gage").replace("Mika", "Gage")))
        for fn in filenames:
            if "mika" in fn.lower() and not fn.startswith("libproot"):
                out.append(("file", os.path.join(dirpath, fn), fn.replace("mika", "gage").replace("Mika", "Gage")))
    out.sort(key=lambda t: len(t[1]), reverse=True)
    return out

total = 0
for _ in range(12):
    ren = scan_renames()
    if not ren:
        break
    for kind, src, new_name in ren:
        dst = os.path.join(os.path.dirname(src), new_name)
        if os.path.exists(src) and not os.path.exists(dst):
            os.rename(src, dst)
            total += 1
print(f"[3] 重命名 {total} 个路径")

# gage/gage 归位：core→core 提升一级；app→assistant
moves = 0
for sub in ["main", "test", "testFixtures", "chatgptCheck"]:
    dd = os.path.join(GAGE, f"core/src/{sub}/kotlin/com/gage/gage")
    if os.path.isdir(dd):
        for child in os.listdir(dd):
            src = os.path.join(dd, child)
            dst = os.path.join(GAGE, f"core/src/{sub}/kotlin/com/gage/{child}")
            if os.path.exists(dst):
                for item in os.listdir(src):
                    shutil.move(os.path.join(src, item), os.path.join(dst, item))
                os.rmdir(src)
            else:
                shutil.move(src, dst)
            moves += 1
        if not os.listdir(dd):
            os.rmdir(dd)
for base in ["main/java", "main/aidl", "test/java", "androidTest/java"]:
    dd = os.path.join(GAGE, f"app/src/{base}/com/gage/gage")
    if os.path.isdir(dd):
        dst_root = os.path.join(GAGE, f"app/src/{base}/com/gage/assistant")
        os.makedirs(dst_root, exist_ok=True)
        for child in os.listdir(dd):
            src = os.path.join(dd, child)
            dst = os.path.join(dst_root, child)
            if os.path.exists(dst):
                for item in os.listdir(src):
                    shutil.move(os.path.join(src, item), os.path.join(dst, item))
                os.rmdir(src)
            else:
                shutil.move(src, dst)
            moves += 1
        if not os.listdir(dd):
            os.rmdir(dd)
print(f"[4] gage/gage 归位 {moves} 处")

# ---------- 5) 补拷树内 README.md（prompts/tools 等）+ 根 README ----------
def xf(c):
    for a, b in [("com.wangzan101.mika.core", "com.gage.core"),
                 ("com.wangzan101.mika", "com.gage.assistant"),
                 ("com/wangzan101/mika/core", "com/gage/core"),
                 ("com/wangzan101/mika", "com/gage/assistant"),
                 ("MIKA", "GAGE"), ("Mika", "Gage"), ("mika", "gage"),
                 ("Gage", "GAGE"), ("wangzan101/GAGE", "hang3600/GAGE"),
                 ("@wangzan101", "@guoge"), ("x.com/wangzan101", "x.com/guoge"),
                 ("Wang Zan", "郭哥"), ("王赞", "郭哥"), ("王贊", "郭哥")]:
        c = c.replace(a, b)
    return c

n = 0
for dirpath, dirnames, filenames in os.walk(SRC):
    dirnames[:] = [d for d in dirnames if d not in EXCLUDE_DIRS]
    for fn in filenames:
        if fn != "README.md":
            continue
        rel = os.path.relpath(os.path.join(dirpath, fn), SRC)
        if rel in ("README.md", "README.en.md"):
            continue
        c = open(os.path.join(dirpath, fn), encoding="utf-8").read()
        dst = os.path.join(GAGE, rel)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        open(dst, "w", encoding="utf-8").write(xf(c))
        n += 1
print(f"[5] 补拷 {n} 个树内 README.md")

readme = open(os.path.join(SRC, "README.md"), encoding="utf-8").read()
open(os.path.join(GAGE, "README.md"), "w", encoding="utf-8").write(xf(readme))
print("[6] 根 README 已同步")

# ---------- 6) 版本号同步 ----------
g = open(os.path.join(GAGE, "app/build.gradle.kts"), encoding="utf-8").read()
ug = open(os.path.join(SRC, "app/build.gradle.kts"), encoding="utf-8").read()
m = re.search(r"versionCode = (\d+)", ug)
m2 = re.search(r'versionName = "([^"]+)"', ug)
if m and m2:
    g = re.sub(r"versionCode = \d+", f"versionCode = {m.group(1)}", g)
    g = re.sub(r'versionName = "[^"]+"', f'versionName = "{m2.group(1)}"', g)
    open(os.path.join(GAGE, "app/build.gradle.kts"), "w", encoding="utf-8").write(g)
    print(f"[7] 版本: versionCode={m.group(1)} versionName={m2.group(1)}")

# ---------- 7) local.properties 防误伤恢复 ----------
lp = os.path.join(GAGE, "local.properties")
content = open(lp, encoding="utf-8").read() if os.path.exists(lp) else ""
if "mika-tooling" not in content:
    open(lp, "w", encoding="utf-8").write("sdk.dir=/Users/Titansong/.local/share/mika-tooling/android-sdk\n")
    print("[8] local.properties 已修正")

# ---------- 8) 残留终检 ----------
bad = 0
for dirpath, dirnames, filenames in os.walk(GAGE):
    if "/.git/" in dirpath.replace("\\", "/") or "/build/" in dirpath.replace("\\", "/"):
        continue
    for fn in filenames:
        if os.path.splitext(fn)[1].lower() not in TEXT_EXT:
            continue
        if fn in KEEP_GAGE:
            continue
        p = os.path.join(dirpath, fn)
        try:
            c = open(p, encoding="utf-8").read()
        except (UnicodeDecodeError, OSError):
            continue
        for kw in ("wangzan101", "Wang Zan", "王赞", "王贊", "com.wangzan101", "com/wangzan101", "MIKA_"):
            if kw in c:
                bad += 1
                if bad <= 8:
                    print("残留:", os.path.relpath(p, GAGE), kw)
                break
print(f"[9] 残留文件: {bad}")
print("DONE")
