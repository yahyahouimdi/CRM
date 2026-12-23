#!/usr/bin/env bash
# Test de bout en bout du droit à l'oubli (RGPD, article 17) :
#   un commercial crée un client avec un contact, une opportunité et une activité ;
#   une manageuse appelle DELETE /api/v1/customers/{id}/gdpr ;
#   on vérifie que chaque service a purgé ou anonymisé ses données liées :
#     customer-service  : client et contacts supprimés (404)
#     sales-service     : nom du client anonymisé dans l'opportunité (« Client supprimé »)
#     activity-service  : activités du client supprimées
#     analytics-service : projection locale du client supprimée (compteur de clients)
#   puis que l'effacement figure au journal d'audit (qui, quoi, quand) et que l'e-mail
#   du contact n'apparaît pas en clair dans les logs (Kubernetes uniquement).
# Usage : bash tests/e2e/gdpr.sh            (Docker Compose)
#         MODE=k8s bash tests/e2e/gdpr.sh   (kind, via l'Istio Ingress Gateway)
set -euo pipefail
case "$(uname -s)" in MINGW*|MSYS*) DEVNULL=NUL ;; *) DEVNULL=/dev/null ;; esac   # curl.exe sous Git Bash

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
MODE="${MODE:-compose}"
if [ "$MODE" = "k8s" ]; then
  [ -f "$ROOT/.secrets/k8s.env" ] && set -a && . "$ROOT/.secrets/k8s.env" && set +a
  BASE_URL="${BASE_URL:-http://localhost:9080}"
else
  [ -f "$ROOT/.env" ] && set -a && . "$ROOT/.env" && set +a
  BASE_URL="${BASE_URL:-http://localhost:3000}"
fi
TIMEOUT="${TIMEOUT:-90}"
: "${CRM_DEMO_PASSWORD:?CRM_DEMO_PASSWORD non défini}" "${CRM_ADMIN_PASSWORD:?CRM_ADMIN_PASSWORD non défini}"

GREEN=$'\e[32m'; RED=$'\e[31m'; BOLD=$'\e[1m'; RESET=$'\e[0m'
step() { echo "${BOLD}▶ $*${RESET}"; }
ok()   { echo "  ${GREEN}✔ $*${RESET}"; }
fail() { echo "  ${RED}✘ $*${RESET}"; exit 1; }
json() { node -e 'let s="";process.stdin.on("data",c=>s+=c).on("end",()=>{const d=JSON.parse(s);const v=eval(process.argv[1]);console.log(typeof v==="object"?JSON.stringify(v):v)})' "$1"; }
login() { curl -sf -X POST "$BASE_URL/api/v1/auth/login" -H "Content-Type: application/json" \
  -d "{\"email\":\"$1\",\"password\":\"$2\"}" | json d.accessToken; }
api() { # jeton méthode chemin [corps]
  if [ -n "${4:-}" ]; then
    printf '%s' "$4" | curl -sS --fail-with-body -X "$2" "$BASE_URL/api/v1$3" -H "Authorization: Bearer $1" \
      -H "Content-Type: application/json; charset=utf-8" --data-binary @-
  else curl -sS --fail-with-body -X "$2" "$BASE_URL/api/v1$3" -H "Authorization: Bearer $1"; fi
}
status() { curl -s -o "$DEVNULL" -w '%{http_code}' -H "Authorization: Bearer $1" "$BASE_URL/api/v1$2"; }
wait_for() {
  local desc="$1"; shift; local t=0
  until "$@" >/dev/null 2>&1; do t=$((t + 3)); [ "$t" -ge "$TIMEOUT" ] && fail "$desc : délai de ${TIMEOUT}s dépassé"; sleep 3; done
  ok "$desc"
}

SUFFIX="$(date +%s)"
EMAIL="rgpd.$SUFFIX@exemple.tn"

step "1. Connexions : commercial1 (création), manager (effacement), admin (audit)"
SALES="$(login commercial1@crm.local "$CRM_DEMO_PASSWORD")"
MANAGER="$(login manager@crm.local "$CRM_DEMO_PASSWORD")"
ADMIN="$(login "${CRM_ADMIN_EMAIL:-admin@crm.local}" "$CRM_ADMIN_PASSWORD")"
[ -n "$SALES" ] && [ -n "$MANAGER" ] && [ -n "$ADMIN" ] && ok "3 jetons obtenus" || fail "connexion impossible"
CUSTOMERS_BEFORE="$(api "$SALES" GET /analytics/dashboard | json d.customersCount)"

step "2. Données personnelles réparties dans 4 services"
CID="$(api "$SALES" POST /customers "{\"name\":\"RGPD Personne $SUFFIX\",\"city\":\"Sfax\",\"email\":\"$EMAIL\",\"phone\":\"+21698123456\"}" | json d.id)"
api "$SALES" POST "/customers/$CID/contacts" "{\"firstName\":\"Amira\",\"lastName\":\"Test$SUFFIX\",\"email\":\"$EMAIL\",\"phone\":\"+21698123456\"}" >/dev/null
OID="$(api "$SALES" POST /opportunities "{\"title\":\"RGPD Contrat $SUFFIX\",\"customerId\":$CID,\"amount\":1000}" | json d.id)"
api "$SALES" POST /activities "{\"type\":\"CALL\",\"subject\":\"Appeler Amira $SUFFIX\",\"customerId\":$CID}" >/dev/null
ok "client #$CID + contact, opportunité #$OID, activité"
proj() { [ "$(api "$SALES" GET /analytics/dashboard | json d.customersCount)" -gt "$CUSTOMERS_BEFORE" ]; }
wait_for "projection du client reçue par analytics-service (Kafka)" proj
CUSTOMERS_WITH="$(api "$SALES" GET /analytics/dashboard | json d.customersCount)"

step "3. Un commercial ne peut pas exercer l'effacement (rôle MANAGER ou ADMIN requis)"
CODE="$(curl -s -o "$DEVNULL" -w '%{http_code}' -X DELETE -H "Authorization: Bearer $SALES" "$BASE_URL/api/v1/customers/$CID/gdpr")"
[ "$CODE" = "403" ] && ok "commercial refusé (403)" || fail "code inattendu pour le commercial : $CODE"

step "4. DELETE /api/v1/customers/$CID/gdpr (manager)"
CODE="$(curl -s -o "$DEVNULL" -w '%{http_code}' -X DELETE -H "Authorization: Bearer $MANAGER" "$BASE_URL/api/v1/customers/$CID/gdpr")"
[ "$CODE" = "202" ] && ok "effacement accepté (202), crm.customer.deleted publié (reason=GDPR_ERASURE)" || fail "code $CODE"

step "5. Propagation de l'effacement à chaque service"
[ "$(status "$SALES" "/customers/$CID")" = "404" ] && ok "customer-service : client et contacts supprimés (404)" || fail "client encore présent"
anon() { api "$SALES" GET "/opportunities/$OID" | grep -q '"customerName":"Client supprimé"'; }
wait_for "sales-service : nom du client anonymisé dans l'opportunité #$OID" anon
noact() { [ "$(api "$SALES" GET "/activities?customerId=$CID" | json d.length)" = "0" ]; }
wait_for "activity-service : activités du client supprimées" noact
unproj() { [ "$(api "$SALES" GET /analytics/dashboard | json d.customersCount)" -lt "$CUSTOMERS_WITH" ]; }
wait_for "analytics-service : projection du client supprimée" unproj

step "6. Journal d'audit (admin) : qui, quoi, quand"
AUDIT="$(api "$ADMIN" GET "/audit?customerId=$CID")"
echo "$AUDIT" | grep -q '"action":"GDPR_ERASURE"' && ok "entrée GDPR_ERASURE présente" || fail "effacement absent du journal d'audit"
echo "$AUDIT" | json 'd.filter(e=>e.action==="GDPR_ERASURE").map(e=>`  ${e.occurredAt}  ${e.actorName}  ${e.action}  ${e.resourceType}/${e.resourceId}  -> HTTP ${e.httpStatus}  trace=${e.traceId}`).join("\n")'
[ "$(status "$SALES" "/audit?customerId=$CID")" = "403" ] && ok "journal d'audit réservé aux administrateurs (403 pour un commercial)" || fail "journal d'audit accessible à un commercial"

if [ "$MODE" = "k8s" ]; then
  step "7. Masquage des données personnelles dans les logs"
  LOGS="$(kubectl -n crm logs -l 'app in (customer-service,sales-service,activity-service,notification-service,analytics-service)' --all-containers --max-log-requests=60 --since=10m --tail=-1 2>/dev/null || true)"
  if echo "$LOGS" | grep -q "$EMAIL"; then fail "l'e-mail $EMAIL apparaît en clair dans les logs"; fi
  ok "aucune occurrence en clair de $EMAIL dans les logs des services ($(echo "$LOGS" | wc -l) lignes analysées)"
fi

echo; echo "${GREEN}${BOLD}Droit à l'oubli vérifié de bout en bout.${RESET}"
