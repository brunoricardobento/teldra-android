#!/usr/bin/env bash
# Sends the APK to VirusTotal and waits for the result.
# A release stops on any detection, unless ACCEPT_ALERTS=true. A test only reports.
# Usage: virustotal.sh <apk>   Environment: VT_KEY, KIND, ACCEPT_ALERTS, GITHUB_STEP_SUMMARY
set -euo pipefail

APK="$1"
API=https://www.virustotal.com/api/v3
fail() { echo "::error::$1"; exit 1; }
soft() { if [ "$KIND" = release ]; then fail "$1"; else echo "::warning::$1"; exit 0; fi; }
# The key goes through stdin, never in the command line
vt() { printf 'x-apikey: %s\n' "$VT_KEY" | curl -sS --fail --retry 3 --retry-delay 20 -H @- "$@"; }

[ -n "${VT_KEY:-}" ] || soft "Falta o segredo VIRUSTOTAL_API_KEY: o APK não foi verificado no VirusTotal."

URL="$(vt "$API/files/upload_url" | jq -r .data)" || soft "O VirusTotal não respondeu."
case "$URL" in https://*.virustotal.com/*) ;; *) soft "O VirusTotal deu um endereço inesperado." ;; esac
ID="$(vt -F "file=@$APK" "$URL" | jq -r .data.id)" || soft "O envio para o VirusTotal falhou."
LINK="https://www.virustotal.com/gui/file/$(sha256sum "$APK" | cut -d' ' -f1)"

STATUS=""
for _ in $(seq 1 "${VT_TRIES:-60}"); do
  sleep "${VT_WAIT:-30}"
  RESULT="$(vt "$API/analyses/$ID")" || continue
  STATUS="$(jq -r .data.attributes.status <<< "$RESULT")"
  [ "$STATUS" = completed ] && break
done
[ "$STATUS" = completed ] || soft "O VirusTotal não acabou a tempo. Vê $LINK"

HITS="$(jq -r '.data.attributes.stats | .malicious + .suspicious' <<< "$RESULT")"
SCANNED="$(jq -r '.data.attributes.stats | .malicious + .suspicious + .undetected + .harmless' <<< "$RESULT")"
[[ "$HITS" =~ ^[0-9]+$ && "$SCANNED" =~ ^[0-9]+$ && "$SCANNED" -gt 0 ]] || soft "O VirusTotal não deu um resultado válido. Vê $LINK"
WHO="$(jq -r '[.data.attributes.results[] | select(.category == "malicious" or .category == "suspicious") | "\(.engine_name): \(.result)"] | join(", ")' <<< "$RESULT")"
echo "VirusTotal: [$HITS de $SCANNED antivírus deram alarme]($LINK)${WHO:+ ($WHO)}" | tee -a "$GITHUB_STEP_SUMMARY"
[ "$HITS" -eq 0 ] && exit 0
if [ "${ACCEPT_ALERTS:-false}" = true ]; then echo "::warning::Alarmes aceites à mão: $WHO"; exit 0; fi
soft "O VirusTotal deu $HITS alarme(s): $WHO. Vê $LINK"
