#!/usr/bin/env python3
"""Complete the interrupted rename pass: deepest-first, iterate to fixpoint."""
import os

GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"

def find_renames():
    out = []
    for dirpath, dirnames, filenames in os.walk(GAGE):
        if "/.git/" in dirpath.replace("\\", "/"):
            continue
        for d in dirnames:
            if "wangzan101" in d or "mika" in d.lower():
                new_name = d.replace("wangzan101", "gage").replace("mika", "gage").replace("Mika", "Gage")
                out.append((os.path.join(dirpath, d), new_name))
        for fn in filenames:
            if "mika" in fn.lower() and not fn.startswith("libproot"):
                out.append((os.path.join(dirpath, fn), fn.replace("mika", "gage").replace("Mika", "Gage")))
    # 深的（长路径）先处理：文件先于其父目录改名
    out.sort(key=lambda t: len(t[0]), reverse=True)
    return out

total = 0
for _ in range(15):
    renames = find_renames()
    if not renames:
        break
    for src, new_name in renames:
        dst = os.path.join(os.path.dirname(src), new_name)
        if os.path.exists(src) and not os.path.exists(dst):
            os.rename(src, dst)
            total += 1
print(f"重命名完成，共 {total} 个")

# 终检
left = []
for dirpath, dirnames, filenames in os.walk(GAGE):
    if "/.git/" in dirpath.replace("\\", "/"):
        continue
    for d in dirnames:
        if "wangzan101" in d or "mika" in d.lower():
            left.append("dir:" + os.path.relpath(os.path.join(dirpath, d), GAGE))
    for fn in filenames:
        if "mika" in fn.lower() and not fn.startswith("libproot"):
            left.append("file:" + os.path.relpath(os.path.join(dirpath, fn), GAGE))
print("残留:", left if left else "无")
