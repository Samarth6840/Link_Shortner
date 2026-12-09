#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"

echo "== LinkPulse demo =="
echo "Base URL: $BASE_URL"
echo

echo "1) Sanity checks"
if command -v redis-cli >/dev/null 2>&1; then
  echo "Redis ping: $(redis-cli ping 2>/dev/null || echo 'unreachable')"
else
  echo "Redis ping: redis-cli not found (skipping)"
fi

if command -v mysql >/dev/null 2>&1; then
  if mysql -uroot -p"${DB_PASSWORD:-}" -e "SELECT 1" >/dev/null 2>&1; then
    echo "MySQL: reachable"
  else
    echo "MySQL: could not connect (check DB_PASSWORD / service)"
  fi
else
  echo "MySQL: mysql client not found (skipping)"
fi
echo

echo "2) Create a short URL"
CREATE_RESP=$(curl -s -X POST "$BASE_URL/api/urls" \
  -H "Content-Type: application/json" \
  -d '{"url":"https://example.com/linkpulse-demo"}')
echo "Response: $CREATE_RESP"

CODE=$(echo "$CREATE_RESP" | sed -n 's/.*"shortCode":"\([^"]*\)".*/\1/p')
if [ -z "$CODE" ]; then
  echo "ERROR: could not extract shortCode. Is the app running on $BASE_URL?"
  exit 1
fi
echo "Short code: $CODE"
echo

echo "3) Redirect twice (check app logs for CACHE MISS then CACHE HIT)"
echo "First redirect (expect 302):"
curl -s -o /dev/null -D - "$BASE_URL/$CODE" | grep -E "HTTP/|Location:" || true
echo
echo "Second redirect (expect 302):"
curl -s -o /dev/null -D - "$BASE_URL/$CODE" | grep -E "HTTP/|Location:" || true
echo

echo "4) Wait for async consumer, then fetch analytics"
sleep 1
ANALYTICS=$(curl -s "$BASE_URL/api/urls/$CODE/analytics")
echo "Analytics: $ANALYTICS"
echo

echo "5) Unknown code returns 404"
curl -s -o /dev/null -D - "$BASE_URL/api/urls/doesnotexist123/analytics" | grep -E "HTTP/|Content-Type:" || true
echo "Body:"
curl -s "$BASE_URL/api/urls/doesnotexist123/analytics"
echo

echo "== Demo complete =="
