#!/usr/bin/env bash
# Runs a real Home Assistant, creates its owner, and lets the iPhone app's own code ($1, see scripts/emulator/peer) use it.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
config=$(mktemp -d)
cp "$here/configuration.yaml" "$config/"
docker run -d --name home-assistant --network host -v "$config:/config" ghcr.io/home-assistant/home-assistant:stable >/dev/null
url=http://127.0.0.1:8123
for _ in $(seq 120); do curl -sf "$url/api/onboarding" >/dev/null && break; sleep 2; done
post() { curl -sfS -X POST "$@"; }
code=$(post "$url/api/onboarding/users" -H 'Content-Type: application/json' \
  -d "{\"client_id\":\"$url/\",\"name\":\"Test\",\"username\":\"test\",\"password\":\"$(openssl rand -hex 12)\",\"language\":\"fr\"}" | jq -r .auth_code)
token=$(post "$url/auth/token" -d grant_type=authorization_code -d "code=$code" --data-urlencode "client_id=$url/" | jq -r .access_token)
curl -sf "$url/api/config" -H "Authorization: Bearer $token" | jq -r '"Home Assistant \(.version)"'
sleep 10 # the demonstration devices
"$1" home "$url" "$token" || { docker logs home-assistant 2>&1 | tail -30; exit 1; }
