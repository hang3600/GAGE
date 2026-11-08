#!/usr/bin/env python3
"""
Sync GAGE with upstream Mika v0.1.38: re-run the rebrand pipeline over the
new upstream tree, keep GAGE-specific files (LICENSE/NOTICE), reapply the
郭哥 rebrand, bump version.
"""
import os
import re
import shutil

SRC = "/tmp/mika-upstream"          # upstream clone (checked out at v0.1.38)
GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"

TEXT_EXT = {
    ".kt", ".java", ".aidl", ".xml", ".kts", ".gradle", ".toml",
    ".properties", ".md", ".json", ".js", ".c", ".h", ".txt", ".html", ".pro",
    ".sh", ".yml", ".yaml", ".csv", ".css", ".cfg",
}
EXCLUDE_DIRS = {"build", ".git", ".gradle", ".mimosa", ".idea", ".creator", ".kotlin"}
SKIP_FILES = {"LICENSE", "NOTICE", "local.properties", "README.md", "README.en.md",
              ".gitignore", "DS_Store"}

RULES = [
    ("com/wangzan101/gage/core", "com/gage/core"),
    ("com/wangzan101/gage", "com/gage/assistant"),
    ("com.wangzan101.mika.core", "com.gage.core"),
    ("com.wangzan101.mika", "com.gage.assistant"),
    ("com.wangzan101", "com.gage"),
    (re.compile(r"\bMika([A-Za-z0-9_]*)"), r"Gage\1"),
    (re.compile(r"\bmika([a-z0-9_]*)"), r"gage\1"),
    (re.compile(r"\bGage\b"), "GAGE"),
    # 郭哥换牌
    ("guoge/GAGE", "guoge/GAGE"),
    ("wangzan101/GAGE", "guoge/GAGE"),
    ("x.com/wangzan101", "x.com/guoge"),
    ("@wangzan101", "@guoge"),
    ("Wang Zan", "郭哥"),
    ("王贊", "郭哥"),
    ("王赞", "郭哥"),
]

# ---------- 1) 清空现有源码树（保留根级 GAGE 文件） ----------
for rel in ["app/src", "core/src", "docs", "tools", "eval", "licenses",
            ".github", "gradle/libs.versions.toml", "settings.gradle.kts",
            "build.gradle.kts", "gradle.properties", "gradlew", "gradlew.bat",
            "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties"]:
    p = os.path.join(GAGE, rel)
    if os.path.isdir(p):
        shutil.rmtree(p)
    elif os.path.exists(p):
        os.remove(p)
print("[0] 旧树已清")

# ---------- 2) 拷贝上游树（tag 已 checkout） ----------
n = 0
for dirpath, dirnames, filenames in os.walk(SRC):
    dirnames[:] = [d for d in dirnames if d not in EXCLUDE_DIRS]
    for fn in filenames:
        if fn in SKIP_FILES:
            continue
        src = os.path.join(dirpath, fn)
        rel = os.path.relpath(src, SRC)
        dst = os.path.join(GAGE, rel)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copy2(src, dst)
        n += 1
print(f"[1] 拷贝 {n} 个文件")

# ---------- 3) 文本换牌 ----------
def transform(content):
    for r in RULES:
        if isinstance(r[0], str):
            content = content.replace(r[0], r[1])
        else:
            content = r[0].sub(r[1], content)
    return content

touched = 0
for dirpath, dirnames, filenames in os.walk(GAGE):
    if "/.git/" in dirpath.replace("\\", "/"):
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
        new = transform(content)
        if new != content:
            open(p, "w", encoding="utf-8").write(new)
            touched += 1
print(f"[2] 换牌 {touched} 个文件")

# ---------- 4) 路径重命名（不动点迭代，修复上次的 walk 缺陷） ----------
def find_renames():
    renames = []
    for dirpath, dirnames, filenames in os.walk(GAGE):
        if "/.git/" in dirpath.replace("\\", "/"):
            continue
        for d in dirnames:
            if "wangzan101" in d or "mika" in d.lower():
                new_name = d.replace("wangzan101", "gage").replace("mika", "gage").replace("Mika", "Gage")
                renames.append(("dir", os.path.join(dirpath, d), new_name))
        for fn in filenames:
            if ("mika" in fn.lower()) and not fn.startswith("libproot"):
                renames.append(("file", os.path.join(dirpath, fn),
                                fn.replace("mika", "gage").replace("Mika", "Gage")))
    return renames

total = 0
for _ in range(10):
    renames = find_renames()
    if not renames:
        break
    for kind, src, new_name in renames:
        dst = os.path.join(os.path.dirname(src), new_name)
        if not os.path.exists(dst):
            os.rename(src, dst)
            total += 1
print(f"[3] 重命名 {total} 个路径")

# ---------- 5) 根 README 换牌 + 版本号同步 ----------
upstream_readme = os.path.join(SRC, "README.md")
if os.path.exists(upstream_readme):
    readme = open(upstream_readme, encoding="utf-8").read()
    open(os.path.join(GAGE, "README.md"), "w", encoding="utf-8").write(transform(readme))
    print("[4] 根 README 同步换牌")

gradle_p = os.path.join(GAGE, "app/build.gradle.kts")
g = open(gradle_p, encoding="utf-8").read()
upstream_gradle = open(os.path.join(SRC, "app/build.gradle.kts"), encoding="utf-8").read()
m = re.search(r"versionCode = (\d+)", upstream_gradle)
m2 = re.search(r'versionName = "([^"]+)"', upstream_gradle)
if m and m2:
    g = re.sub(r"versionCode = \d+", f"versionCode = {m.group(1)}", g)
    g = re.sub(r'versionName = "[^"]+"', f'versionName = "{m2.group(1)}"', g)
    open(gradle_p, "w", encoding="utf-8").write(g)
    print(f"[5] 版本同步: versionCode={m.group(1)} versionName={m2.group(1)}")

# ---------- 6) 终检 ----------
left = 0
for dirpath, dirnames, filenames in os.walk(GAGE):
    if "/.git/" in dirpath.replace("\\", "/") or "/build/" in dirpath.replace("\\", "/"):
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
        for kw in ("com.wangzan101", "com/wangzan101", "Wang Zan", "王赞", "王贊"):
            if kw in content and "guoge/GAGE" not in content[:0]:
                left += 1
                if left <= 8:
                    print("残留:", os.path.relpath(p, GAGE), kw)
                break
print(f"[6] 残留问题文件: {left}")
print("DONE")
