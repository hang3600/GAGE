#!/usr/bin/env python3
"""Fix app-test failures: case-demo string, de-CJK Latin locales (Guo Ge), keep 郭哥 zh-only."""
import glob
import os

GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"

# 1) 大小写不敏感演示自洽
p = os.path.join(GAGE, "app/src/test/java/com/gage/assistant/selfcheck/SelfCheckTextTest.kt")
c = open(p, encoding="utf-8").read()
c = c.replace('SelfCheckText.contains("MIKA 123", "GAGE 123")', 'SelfCheckText.contains("GAGE 123", "gage 123")')
open(p, "w", encoding="utf-8").write(c)
print("✓ SelfCheckTextTest 大小写演示已修正")

# 2) 非中文 locale：郭哥 -> Guo Ge；中文 locale 保留
n = 0
for path in glob.glob(os.path.join(GAGE, "app/src/main/res/values*/strings_about.xml")) + \
            glob.glob(os.path.join(GAGE, "app/src/main/res/values*/strings_chat.xml")):
    is_zh = "/values-zh/" in path or "zh+Hant" in path
    c = open(path, encoding="utf-8").read()
    new = c
    if not is_zh:
        new = new.replace("郭哥", "Guo Ge")
    if new != c:
        open(path, "w", encoding="utf-8").write(new)
        n += 1
print(f"✓ {n} 个 locale 修正（郭哥 仅保留在 zh/zh-Hant）")
