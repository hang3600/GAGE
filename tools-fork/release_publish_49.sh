#!/bin/bash
# 发布 GAGE v0.1.49：建 Release + 上传 APK（每步带重试）
set -u
TOKEN=$(cat /tmp/gage_token)
APK=/Users/Titansong/Documents/Trae-CN/GAGE/app/build/outputs/apk/debug/app-debug.apk
LOG=/tmp/gage_rel49b.log
TAG=v0.1.49

api() {
  local out=""
  for i in $(seq 1 15); do
    out=$(curl -s -m 15 -H "Authorization: Bearer $TOKEN" -H "Accept: application/vnd.github+json" "$@" 2>/dev/null)
    [ -n "$out" ] && { echo "$out"; return 0; }
    sleep 2
  done
  echo ""
}

echo "=== 建 Release v0.1.49 ===" > $LOG
BODY=$(api https://api.github.com/repos/wangzan101/Mika/releases/latest | python3 -c "
import sys, json
try:
    d = json.load(sys.stdin)
    c = d.get('body') or 'GAGE v0.1.49 与上游 GAGE v0.1.49 同步。'
except Exception:
    c = 'GAGE v0.1.49 与上游 GAGE v0.1.49 同步。'
for a, b in [('GAGE-v0.1.49-arm64.apk', 'GAGE-v0.1.49-arm64.apk'),
             ('GAGE-v0.1.49.apk', 'GAGE-v0.1.49.apk'),
             ('GAGE-v0.1.49', 'GAGE-v0.1.49'),
             ('GAGE', 'GAGE')]:
    c = c.replace(a, b)
c += '\n\n---\n\nGAGE：Apache-2.0 衍生自 GAGE（hang3600/GAGE），包名 com.gage.assistant，版本与上游同步。\n'
import json
print(json.dumps(c, ensure_ascii=False))
")
echo "说明长度: ${#BODY}" >> $LOG

REL_ID=""
for attempt in 1 2 3; do
  R=$(api -X POST https://api.github.com/repos/hang3600/GAGE/releases \
    -d "{\"tag_name\":\"$TAG\",\"target_commitish\":\"main\",\"name\":\"GAGE $TAG\",\"body\":$BODY,\"prerelease\":false}")
  REL_ID=$(echo "$R" | python3 -c "
import sys, json
try: print(json.load(sys.stdin).get('id',''))
except Exception: print('')" 2>/dev/null)
  [ -n "$REL_ID" ] && { echo "✓ Release id=$REL_ID（第 $attempt 次）" >> $LOG; break; }
  # 已存在 v0.1.49 Release 则复用
  REL_ID=$(api https://api.github.com/repos/hang3600/GAGE/releases/latest | python3 -c "
import sys, json
try:
    d = json.load(sys.stdin)
    print(d.get('id','') if d.get('tag_name') == 'v0.1.49' else '')
except Exception: print('')" 2>/dev/null)
  [ -n "$REL_ID" ] && { echo "✓ 复用已存在 Release id=$REL_ID" >> $LOG; break; }
  echo "建 Release 尝试 $attempt 失败" >> $LOG
  sleep 4
done
[ -z "$REL_ID" ] && { echo "无 Release id，中止" >> $LOG; exit 1; }

echo "=== 上传 APK（重试 ×6）===" >> $LOG
for attempt in 1 2 3 4 5 6; do
  UP=$(curl -s -m 1200 \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/vnd.android.package-archive" \
    --data-binary @$APK \
    "https://uploads.github.com/repos/hang3600/GAGE/releases/$REL_ID/assets?name=GAGE-v0.1.49-arm64.apk" 2>/dev/null)
  OK=$(echo "$UP" | python3 -c "
import sys, json
try:
    d = json.load(sys.stdin)
    print('OK' if d.get('state') == 'uploaded' else '')
except Exception: print('')" 2>/dev/null)
  [ "$OK" = "OK" ] && { echo "✓ APK 上传成功（第 $attempt 次）" >> $LOG; break; }
  echo "上传尝试 $attempt 失败" >> $LOG
  sleep 5
done

echo "=== 验证 latest ===" >> $LOG
api https://api.github.com/repos/hang3600/GAGE/releases/latest | python3 -c "
import sys, json
try:
    d = json.load(sys.stdin)
    print('tag:', d.get('tag_name'), '| assets:', [(a['name'], f\"{a['size']/1e6:.1f}MB\") for a in d.get('assets', [])])
except Exception as e: print('验证:', e)
" >> $LOG
echo "PUBLISH_DONE" >> $LOG
