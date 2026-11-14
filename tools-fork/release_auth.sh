#!/bin/bash
# 等 GitHub OAuth 限流解除 → 取新设备码 → 自动开授权页 → 温和轮询 → 存 token
# （由 GAGE 发布流程调用；用户在浏览器点一次授权即可）
set -u
LOG=/tmp/gage_release_auth.log
echo "等待限流解除（20 分钟）…" > $LOG
sleep 1220

for attempt in 1 2 3 4 5; do
  echo "[$(date +%H:%M:%S)] 取设备码（第 $attempt 轮）…" >> $LOG
  for i in 1 2 3 4 5 6; do
    R=$(curl -s -m 12 https://github.com/login/device/code \
      -d client_id=178c6fc778ccc68e1d6a \
      -d scope="repo workflow admin:public_key" \
      -H "Accept: application/json" 2>/dev/null)
    CODE=$(echo "$R" | python3 -c "import sys,json; print(json.load(sys.stdin).get('user_code',''))" 2>/dev/null)
    [ -n "$CODE" ] && break
    sleep 5
  done
  [ -z "$CODE" ] && { echo "取码失败，10 秒后重来" >> $LOG; sleep 10; continue; }

  echo "$R" > /tmp/gage_device_release.json
  DEV=$(python3 -c "import json; print(json.load(open('/tmp/gage_device_release.json'))['device_code'])")
  echo "USER_CODE: $CODE" >> $LOG
  open "https://github.com/login/device?user_code=$CODE"

  # 温和轮询：间隔 12 秒（远低于限流阈值），授权后 1-2 次请求内必得
  for i in $(seq 1 60); do
    RR=$(curl -s -m 10 https://github.com/login/oauth/access_token \
      -d client_id=178c6fc778ccc68e1d6a \
      -d device_code=$DEV \
      -d grant_type=urn:ietf:params:oauth:grant-type:device_code \
      -H "Accept: application/json" 2>/dev/null)
    TOKEN=$(echo "$RR" | python3 -c "import sys,json; print(json.load(sys.stdin).get('access_token',''))" 2>/dev/null)
    if [ -n "$TOKEN" ]; then
      printf '%s' "$TOKEN" > /tmp/gage_token
      echo "TOKEN_SAVED" >> $LOG
      exit 0
    fi
    ERR=$(echo "$RR" | python3 -c "import sys,json; print(json.load(sys.stdin).get('error',''))" 2>/dev/null)
    [ -n "$ERR" ] && [ "$ERR" != "authorization_pending" ] && [ "$ERR" != "slow_down" ] && { echo "FLOW_ERROR: $ERR" >> $LOG; break; }
    sleep 12
  done
done
echo "多轮未成功" >> $LOG
