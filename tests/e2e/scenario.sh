#!/usr/bin/env bash
# Scénario de bout en bout du CRM :
#   connexion -> création d'un client -> opportunité -> NOUVEAU..GAGNÉ
#   -> e-mail visible dans Mailpit -> KPI mis à jour -> message dans Kafka et RabbitMQ
#   -> notification in-app.
# Usage : bash tests/e2e/scenario.sh                 (Docker Compose, valeurs par défaut)
#         MODE=k8s bash tests/e2e/scenario.sh        (kind : Istio Ingress Gateway sur :9080,
#                                                     Mailpit et RabbitMQ via kubectl port-forward)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
MODE="${MODE:-compose}"
if [ "$MODE" = "k8s" ]; then
  # Valeurs générées par scripts/seal-secrets.sh (locales, ignorées par Git)
  [ -f "$ROOT/.secrets/k8s.env" ] && set -a && . "$ROOT/.secrets/k8s.env" && set +a
  BASE_URL="${BASE_URL:-http://localhost:9080}"
  MAILPIT_URL="${MAILPIT_URL:-http://localhost:18025}"
  RABBITMQ_URL="${RABBITMQ_URL:-http://localhost:25672}"
  export MSYS_NO_PATHCONV=1
  kubectl -n crm-data port-forward svc/mailpit 18025:8025 >/dev/null 2>&1 & PF1=$!
  kubectl -n crm-data port-forward svc/rabbitmq 25672:15672 >/dev/null 2>&1 & PF2=$!
  trap 'kill $PF1 $PF2 2>/dev/null || true' EXIT
  sleep 3
else
  [ -f "$ROOT/.env" ] && set -a && . "$ROOT/.env" && set +a
fi

BASE_URL="${BASE_URL:-http://localhost:3000}"
MAILPIT_URL="${MAILPIT_URL:-http://localhost:8025}"
RABBITMQ_URL="${RABBITMQ_URL:-http://localhost:15672}"
TIMEOUT="${TIMEOUT:-90}"
USER_EMAIL="${E2E_USER:-commercial1@crm.local}"
USER_PASSWORD="${E2E_PASSWORD:-${CRM_DEMO_PASSWORD:?CRM_DEMO_PASSWORD non défini (.env)}}"

GREEN=$'\e[32m'; RED=$'\e[31m'; BOLD=$'\e[1m'; RESET=$'\e[0m'
step() { echo "${BOLD}▶ $*${RESET}"; }
ok()   { echo "  ${GREEN}✔ $*${RESET}"; }
fail() { echo "  ${RED}✘ $*${RESET}"; exit 1; }

# Lecture JSON : jq s'il est installé, sinon Node.js (expression JavaScript sur « d »)
json() {
  if command -v jq >/dev/null 2>&1; then jq -r "$1"; else
    node -e 'let s="";process.stdin.on("data",c=>s+=c).on("end",()=>{const d=JSON.parse(s);const v=eval(process.argv[1]);console.log(typeof v==="object"?JSON.stringify(v):v)})' "$2"; fi
}
api() { # méthode chemin [corps] ; le corps passe par stdin pour rester en UTF-8 (Git Bash sous Windows)
  if [ -n "${3:-}" ]; then
    printf '%s' "$3" | curl -sS --fail-with-body -X "$1" "$BASE_URL/api/v1$2" -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json; charset=utf-8" --data-binary @-
  else
    curl -sS --fail-with-body -X "$1" "$BASE_URL/api/v1$2" -H "Authorization: Bearer $TOKEN"
  fi
}
wait_for() { # description commande...
  local desc="$1"; shift; local t=0
  until "$@" >/dev/null 2>&1; do
    t=$((t + 3)); [ "$t" -ge "$TIMEOUT" ] && fail "$desc : délai de ${TIMEOUT}s dépassé"; sleep 3
  done
  ok "$desc"
}

SUFFIX="$(date +%s)"
CUSTOMER_NAME="E2E Société $SUFFIX"
OPP_TITLE="E2E Contrat $SUFFIX"
AMOUNT=12345

step "1. Connexion ($USER_EMAIL) via auth-service"
TOKEN="$(curl -sf -X POST "$BASE_URL/api/v1/auth/login" -H "Content-Type: application/json" \
  -d "{\"email\":\"$USER_EMAIL\",\"password\":\"$USER_PASSWORD\"}" | json .accessToken d.accessToken)"
[ -n "$TOKEN" ] && ok "JWT RS256 obtenu" || fail "connexion impossible"

step "2. État initial du tableau de bord (analytics-service)"
WON_BEFORE="$(api GET /analytics/dashboard | json .wonRevenue d.wonRevenue)"
ok "CA gagné avant : $WON_BEFORE"

step "3. Création d'un client (customer-service -> crm.customer.created)"
CUSTOMER_ID="$(api POST /customers "{\"name\":\"$CUSTOMER_NAME\",\"city\":\"Tunis\",\"industry\":\"Test\"}" | json .id d.id)"
ok "client #$CUSTOMER_ID créé"

step "4. Création d'une opportunité (sales-service, vérifie le client via Dapr service invocation)"
OPP_ID="$(api POST /opportunities "{\"title\":\"$OPP_TITLE\",\"customerId\":$CUSTOMER_ID,\"amount\":$AMOUNT}" | json .id d.id)"
ok "opportunité #$OPP_ID créée (étape NEW)"

step "5. Progression NEW -> QUALIFIED -> PROPOSAL -> WON"
for stage in QUALIFIED PROPOSAL WON; do
  got="$(api PATCH "/opportunities/$OPP_ID/stage" "{\"stage\":\"$stage\"}" | json .stage d.stage)"
  [ "$got" = "$stage" ] || fail "étape $stage refusée"
done
ok "opportunité gagnée (événements stage-changed + opportunity-won dans l'outbox)"

step "6. E-mail « Opportunité gagnée » reçu dans Mailpit (Kafka -> notification-service -> RabbitMQ -> SMTP)"
mail_received() { curl -sf "$MAILPIT_URL/api/v1/search?query=$(printf 'subject:"%s"' "$OPP_TITLE" | sed 's/ /%20/g; s/"/%22/g')" | grep -q "\"messages_count\":[1-9]"; }
wait_for "e-mail visible dans Mailpit ($MAILPIT_URL)" mail_received

step "7. KPI mis à jour dans le tableau de bord (Kafka -> analytics-service)"
kpi_updated() {
  local now; now="$(api GET /analytics/dashboard | json .wonRevenue d.wonRevenue)"
  node -e "process.exit(Math.abs($now - $WON_BEFORE - $AMOUNT) < 0.01 ? 0 : 1)"
}
wait_for "CA gagné augmenté de $AMOUNT TND" kpi_updated

step "8. Tâche de kick-off créée automatiquement (Kafka -> activity-service)"
kickoff() { api GET "/activities?opportunityId=$OPP_ID" | grep -q "Kick-off client"; }
wait_for "tâche « Kick-off client » présente" kickoff

step "9. Notification in-app (RabbitMQ -> notification-service -> Redis)"
inapp() { api GET /notifications | grep -q "$OPP_TITLE"; }
wait_for "notification in-app reçue" inapp

step "10. Message présent dans Kafka (topic crm.sales.opportunity-won)"
# Sortie capturée d'abord : avec pipefail, « grep -q » fermerait le tube (SIGPIPE) et ferait échouer le test.
CONSUMER=(/opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092
  --topic crm.sales.opportunity-won --from-beginning --timeout-ms 10000)
if [ "$MODE" = "k8s" ]; then
  kafka_dump="$(kubectl -n crm-data exec crm-kafka-dual-role-0 -- "${CONSUMER[@]}" 2>/dev/null || true)"
else
  kafka_dump="$(cd "$ROOT" && MSYS_NO_PATHCONV=1 docker compose exec -T kafka "${CONSUMER[@]}" 2>/dev/null || true)"
fi
{
  grep -q "\"opportunityId\":$OPP_ID," <<<"$kafka_dump" && ok "CloudEvent trouvé dans Kafka" || fail "message absent de Kafka"

  # Broker actif du composant crm-notifications (bascule possible avec scripts/switch-broker.sh)
  BROKER_TYPE="pubsub.rabbitmq"
  [ "$MODE" = "k8s" ] && BROKER_TYPE="$(kubectl -n crm get components.dapr.io crm-notifications -o jsonpath='{.spec.type}')"
  if [ "$BROKER_TYPE" = "pubsub.redis" ]; then
    step "11. Commandes passées par Redis Streams (stream notifications.email, broker basculé)"
    stream_len="$(kubectl -n crm-data exec redis-0 -c redis -- sh -c 'redis-cli --no-auth-warning -a "$REDIS_PASSWORD" XLEN notifications.email' 2>/dev/null | tr -d '\r')"
    [ "${stream_len:-0}" -gt 0 ] && ok "$stream_len message(s) dans le stream Redis notifications.email" || fail "aucun message dans Redis Streams"
  else
    step "11. Commandes passées par RabbitMQ (exchange notifications.email)"
    published="$(curl -sf -u "$RABBITMQ_USER:$RABBITMQ_PASSWORD" "$RABBITMQ_URL/api/exchanges/%2F/notifications.email" \
      | json '.message_stats.publish_in // 0' '(d.message_stats||{}).publish_in||0')"
    [ "${published:-0}" -gt 0 ] && ok "$published message(s) publiés sur l'exchange RabbitMQ" || fail "aucun message dans RabbitMQ"
  fi
}

echo; echo "${GREEN}${BOLD}Scénario de bout en bout réussi${RESET} (client #$CUSTOMER_ID, opportunité #$OPP_ID)"
