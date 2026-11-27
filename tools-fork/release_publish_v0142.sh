#!/bin/bash
# 发布 GAGE v0.1.42：建 Release + 上传 APK（每步带重试）
set -u
TOKEN=$(cat /tmp/gage_token)
APK=/Users/Titansong/Documents/Trae-CN/GAGE/app/build/outputs/apk/debug/app-debug.apk
LOG=/tmp/gage_release42.log
TAG=v0.1.42

api() {
  local out=""
  for i in 1 2 3 4 5 6; do
    out=$(curl -s -m 15 -H "Authorization: Bearer $TOKEN" -H "Accept: application/vnd.github+json" "$@" 2>/dev/null)
    [ -n "$out" ] && { echo "$out"; return 0; }
    sleep 2
  done
  echo ""
}

echo "=== 1. 发布说明 ===" > $LOG
BODY=$(api https://api.github.com/repos/wangzan101/Mika/releases/latest | python3 -c "
import sys, json
try:
    d = json.load(sys.stdin)
    c = d.get('body') or ''
except Exception:
    c = 'GAGE v0.1.42 与上游 GAGE v0.1.42 同步。'
for a, b in [('GAGE-v0.1.42-arm64.apk', 'GAGE-v0.1.42-arm64.apk'),
             ('GAGE-v0.1.42.apk', 'GAGE-v0.1.42.apk'),
             ('GAGE-v0.1.42', 'GAGE-v0.1.42'),
             ('GAGE', 'GAGE')]:
    c = c.replace(a, b)
c += '\n\n---\n\nGAGE：Apache-2.0 衍生自 GAGE（hang3600/GAGE），包名 com.gage.assistant，版本与上游同步。\n'
import json
print(json.dumps(c, ensure_ascii=False))
")
echo "说明长度: ${#BODY}" >> $LOG

echo "=== 2. 创建 Release（已存在则复用）===" >> $LOG
R=$(api -X POST https://api.github.com/repos/hang3600/GAGE/releases \
  -d "{\"tag_name\":\"$TAG\",\"target_commitish\":\"main\",\"name\":\"GAGE $TAG\",\"body\":$BODY,\"prerelease\":false}")
REL_ID=$(echo "$R" | python3 -c "import sys,json; print(json.load(sys.stdin).get('id',''))" 2>/dev/null)
if [ -z "$REL_ID" ]; then
  REL_ID=$(api https://api.github.com/repos/hang3600/GAGE/releases/latest | python3 -c "
import sys, json
d = json.load(sys.stdin)
print(d.get('id','') if d.get('tag_name') == '$TAG' else '')" 2>/dev/null)
fi
echo "Release id: $REL_ID" >> $LOG
[ -z "$REL_ID" ] && { echo "无法获得 Release id" >> $LOG; exit 1; }

echo "=== 3. 上传 APK（带重试）===" >> $LOG
UPLOADED=""
for attempt in 1 2 3 4; do
  UP=$(curl -s -m 1200 \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/vnd.android.package-archive" \
    --data-binary @$APK \
    "https://uploads.github.com/repos/hang3600/GAGE/releases/$REL_ID/assets?name=GAGE-$TAG-arm64.apk" 2>/dev/null)
  UPLOADED=$(echo "$UP" | python3 -c "
import sys, json
try:
    d = json.load(sys.stdin)
    print('OK' if d.get('state') == 'uploaded' else '')
except Exception:
    pass" 2>/dev/null)
  [ "$UPLOADED" = "OK" ] && { echo "✓ 上传成功（第 $attempt 次）" >> $LOG; break; }
  echo "上传尝试 $attempt 失败，5 秒后重试" >> $LOG
  sleep 5
done

echo "=== 4. 验证 latest ===" >> $LOG
api https://api.github.com/repos/hang3600/GAGE/releases/latest | python3 -c "
import sys, json
try:
    d = json.load(sys.stdin)
    print('tag:', d.get('tag_name'), '| assets:', [(a['name'], f\"{a['size']/1e6:.1f}MB\") for a in d.get('assets', [])])
except Exception as e:
    print('验证失败:', e)
" >> $LOG
echo "PUBLISH_DONE" >> $LOG
