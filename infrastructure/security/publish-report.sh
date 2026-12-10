#!/usr/bin/env bash
# Publishes the security report as the GitHub issue of the day (security workflow).
#
# Usage: publish-report.sh REPORT_MD SUMMARY_JSON
# Needs: gh authenticated with a token that can write issues (GH_TOKEN), GITHUB_REPOSITORY.
#
# One issue per day (UTC), labelled "relatorio-seguranca":
#   - first run of the day: opens the issue and closes the previous days' reports;
#   - later runs: add a comment only when the findings changed (fingerprint differs).
set -euo pipefail

report="${1:?report markdown}"
summary="${2:?summary json}"
label="relatorio-seguranca"
today="$(date -u +%F)"
title="Relatório de segurança — ${today}"

fingerprint="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["fingerprint"])' "$summary")"

gh label create "$label" --color B60205 \
  --description "Relatório automático do workflow security" 2>/dev/null || true

existing="$(gh issue list --label "$label" --state open --limit 50 --json number,title \
  --jq ".[] | select(.title == \"${title}\") | .number" | head -n 1)"

if [[ -z "$existing" ]]; then
  url="$(gh issue create --title "$title" --label "$label" --body-file "$report")"
  number="${url##*/}"
  echo "opened report issue #${number}"
  for old in $(gh issue list --label "$label" --state open --limit 50 --json number \
    --jq ".[].number"); do
    if [[ "$old" != "$number" ]]; then
      gh issue close "$old" --comment "Substituído pelo relatório de hoje: #${number}."
    fi
  done
  exit 0
fi

previous="$(gh issue view "$existing" --json body,comments \
  --jq '[.body] + [.comments[].body] | join("\n")' \
  | sed -n 's/.*<!-- fingerprint: \([0-9a-f]*\) -->.*/\1/p' | tail -n 1)"

if [[ "$previous" == "$fingerprint" ]]; then
  echo "report issue #${existing}: findings unchanged, nothing to add"
else
  gh issue comment "$existing" --body-file "$report"
  echo "report issue #${existing}: findings changed, comment added"
fi
