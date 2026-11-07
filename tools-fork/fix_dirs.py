#!/usr/bin/env python3
"""Fix missed nested dir renames from fork.py: com/gage/mika -> com/gage/{core|assistant}."""
import os
import shutil

GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"

moves = []
for sub in ["main", "test", "testFixtures", "chatgptCheck"]:
    mika_dir = os.path.join(GAGE, f"core/src/{sub}/kotlin/com/gage/mika")
    if os.path.isdir(mika_dir):
        for child in os.listdir(mika_dir):
            src = os.path.join(mika_dir, child)
            # core 模块的包是 com.gage.core；testFixtures/chatgptCheck 里同样
            target = os.path.join(GAGE, f"core/src/{sub}/kotlin/com/gage/{child}")
            if os.path.exists(target):
                # 合并：逐项搬入
                for item in os.listdir(src):
                    shutil.move(os.path.join(src, item), os.path.join(target, item))
                os.rmdir(src)
            else:
                shutil.move(src, target)
            moves.append(f"core/{sub}: {child}")
        if not os.listdir(mika_dir):
            os.rmdir(mika_dir)

for base in ["main/java", "main/aidl", "test/java", "androidTest/java"]:
    mika_dir = os.path.join(GAGE, f"app/src/{base}/com/gage/mika")
    if os.path.isdir(mika_dir):
        target = os.path.join(GAGE, f"app/src/{base}/com/gage/assistant")
        if os.path.exists(target):
            for item in os.listdir(mika_dir):
                shutil.move(os.path.join(mika_dir, item), os.path.join(target, item))
            os.rmdir(mika_dir)
        else:
            shutil.move(mika_dir, target)
        moves.append(f"app/{base}: assistant")

# tools 里的漏网目录
for dirpath, dirnames, _ in os.walk(GAGE):
    for d in list(dirnames):
        if "mika" in d.lower() or "Mika" in d:
            src = os.path.join(dirpath, d)
            dst = os.path.join(dirpath, d.replace("mika", "gage").replace("Mika", "Gage"))
            if not os.path.exists(dst):
                os.rename(src, dst)
                moves.append(f"tools: {d} -> {d.replace('mika','gage')}")

for m in moves:
    print("moved:", m)

# 终检：还有没有 mika/wangzan101 目录
left = []
for dirpath, dirnames, _ in os.walk(GAGE):
    if any(x in dirpath for x in ("/.git/", "/build/")):
        continue
    for d in dirnames:
        if "mika" in d.lower() or "wangzan" in d.lower():
            left.append(os.path.join(dirpath, d))
print("剩余 mika 目录:", len(left))
for p in left:
    print("  ", p)
print("DONE")
