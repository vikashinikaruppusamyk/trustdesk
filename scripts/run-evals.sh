#!/usr/bin/env sh
# Runs the TrustDesk eval suite against a running app and saves the report.
# Usage: ./scripts/run-evals.sh [base_url]   (token from MANAGER_TOKEN, default manager-demo-token)
set -eu
BASE_URL="${1:-http://localhost:8080}"
TOKEN="${MANAGER_TOKEN:-manager-demo-token}"
AUTH="Authorization: Bearer $TOKEN"

ID=$(curl -fsS -X POST -H "$AUTH" "$BASE_URL/api/evals" | sed -n 's/.*"eval_run_id":"\([^"]*\)".*/\1/p')
echo "Started $ID"
STATUS=running
while [ "$STATUS" = "running" ]; do
  sleep 2
  STATUS=$(curl -fsS -H "$AUTH" "$BASE_URL/api/evals/$ID" | sed -n 's/.*"status":"\([^"]*\)".*/\1/p' | head -1)
  echo "  status: $STATUS"
done

mkdir -p reports
curl -fsS -H "$AUTH" "$BASE_URL/api/evals/$ID" > "reports/$ID.json"
curl -fsS -H "$AUTH" "$BASE_URL/api/evals/$ID/report.md" > "reports/$ID.md"
sed -n '/## Summary/,/## Adversarial/p' "reports/$ID.md"
echo "Report saved to reports/$ID.md and reports/$ID.json"
[ "$STATUS" = "completed" ]
