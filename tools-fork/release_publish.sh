#!/bin/bash
# 用 /tmp/gage_token 发布 GAGE v0.1.40 Release 并上传 APK
set -eu
TOKEN=$(cat /tmp/gage_token)
APK=/Users/Titansong/Documents/Trae-CN/GAGE/app/build/outputs/apk/debug/app-debug.apk
LOG=/tmp/gage_release.log

api() { curl -s -m 20 -H "Authorization: Bearer $TOKEN" -H "Accept: application/vnd.github+json" "$@" 2>/dev/null; }

echo "=== 1. 创建 Release v0.1.40 ===" > $LOG
# 发布说明：上游 v0.1.40 notes 换牌版
BODY=$(python3 - <<'PYEOF'
c = open('/tmp/upstream_notes.txt', encoding='utf-8').read()
for a, b in [("GAGE-v0.1.40-arm64.apk", "GAGE-v0.1.40-arm64.apk"),
             ("GAGE-v0.1.40.apk", "GAGE-v0.1.40.apk"),
             ("GAGE-v0.1.40", "GAGE-v0.1.40"),
             ("GAGE", "GAGE")]:
    c = c.replace(a, b)
c += "\n\n---\n\nGAGE：Apache-2.0 衍生自 GAGE（hang3600/GAGE），包名 com.gage.assistant，版本与上游同步。\n"
import json
print(json.dumps(c, ensure_ascii=False))
PYEOF
)
R=$(api -X POST https://api.github.com/repos/hang3600/GAGE/releases \
  -d "{\"tag_name\":\"v0.1.40\",\"target_commitish\":\"main\",\"name\":\"GAGE v0.1.40\",\"body\":$BODY,\"prerelease\":false}")
REL_ID=$(echo "$R" | python3 -c "import sys,json; print(json.load(sys.stdin).get('id',''))")
REL_URL=$(echo "$R" | python3 -c "import sys,json; print(json.load(sys.stdin).get('html_url',''))")
if [ -n "$REL_ID" ]; then
  echo "✓ Release 创建成功 id=$REL_ID $REL_URL" >> $LOG
else
  echo "创建失败: $(echo "$R" | head -c 300)" >> $LOG
  # 已存在？查 latest
  REL_ID=$(api https://api.github.com/repos/hang3600/GAGE/releases/latest | python3 -c "import sys,json; print(json.load(sys.stdin).get('id',''))")
  echo "改用已有 Release id=$REL_ID" >> $LOG
fi

echo "=== 2. 上传 APK（101MB）===" >> $LOG
UP=$(curl -s -m 900 \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/vnd.android.package-archive" \
  --data-binary @$APK \
  "https://uploads.github.com/repos/hang3600/GAGE/releases/$REL_ID/assets?name=GAGE-v0.1.40-arm64.apk" 2>/dev/null)
echo "$UP" | python3 -c "
import sys, json
d = json.load(sys.stdin)
if 'state' in d: print('✓ 资产上传成功:', d['name'], d['state'], f\"{d['size']/1e6:.1f}MB\")
else: print('上传返回:', str(d)[:300])
" >> $LOG

echo "=== 3. 验证 latest ===" >> $LOG
api https://api.github.com/repos/hang3600/GAGE/releases/latest | python3 -c "
import sys, json
d = json.load(sys.stdin)
assets = [(a['name'], f\"{a['size']/1e6:.1f}MB\") for a in d.get('assets', [])]
print('tag:', d.get('tag_name'), '| assets:', assets)
" >> $LOG
echo "PUBLISH_DONE" >> $LOG
