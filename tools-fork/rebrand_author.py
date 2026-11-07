#!/usr/bin/env python3
"""Rebrand person name in GAGE UI strings: 王赞/Wang Zan -> 郭哥, handle -> @guoge."""
import glob
import os

GAGE = "/Users/Titansong/Documents/Trae-CN/GAGE"

REPL = [
    # 关于页作者名（全语言）
    ("Made by Wang Zan", "Made by 郭哥"),
    ("制作: Wang Zan", "制作: 郭哥"),
    ("由 王赞 开发", "由 郭哥 开发"),
    ("由 王贊 開發", "由 郭哥 開發"),
    ("Wang Zan 제작", "郭哥 제작"),
    ("制作: Wang Zan ·", "制作: 郭哥 ·"),
    ("Автор: Wang Zan", "Автор: 郭哥"),
    ("Feito por Wang Zan", "Feito por 郭哥"),
    ("Hecho por Wang Zan", "Hecho por 郭哥"),
    ("Dibuat oleh Wang Zan", "Dibuat oleh 郭哥"),
    ("من إعداد Wang Zan", "من إعداد 郭哥"),
    # 聊天示例：账号名与 handle
    ("搜索博主“王赞不赞”", "搜索博主“郭哥”"),
    ("搜尋博主「王赞不赞」", "搜尋博主「郭哥」"),
    ("Wang Zan（@wangzan101）", "郭哥（@guoge）"),
    ("Wang Zan(@NASA)", "郭哥(@guoge)"),
    ("Wang Zan (@wangzan101)", "郭哥 (@guoge)"),
]

touched = 0
for pattern in ["strings_about.xml", "strings_chat.xml"]:
    for path in glob.glob(os.path.join(GAGE, f"app/src/main/res/**/{pattern}"), recursive=True):
        content = open(path, encoding="utf-8").read()
        new = content
        for a, b in REPL:
            new = new.replace(a, b)
        if new != content:
            open(path, "w", encoding="utf-8").write(new)
            touched += 1
            print("updated:", os.path.relpath(path, GAGE))

# 终检：res 里不应再有王赞/Wang Zan（@handle 除外确认）
left = []
for path in glob.glob(os.path.join(GAGE, "app/src/main/res/**/*.xml"), recursive=True):
    content = open(path, encoding="utf-8").read()
    for kw in ("王赞", "王贊", "Wang Zan"):
        if kw in content:
            left.append(f"{os.path.relpath(path, GAGE)}: {kw}")
print(f"残留: {left or '无'}")
print(f"共更新 {touched} 个文件")
