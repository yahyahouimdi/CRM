#!/usr/bin/env bash
# Démo supervision : on « tue » la base de sales-service (instance CloudNativePG mise en
# hibernation), Prometheus ne collecte plus cnpg_collector_up, l'alerte CRMDatabaseDown passe
# en firing après 1 min, Alertmanager envoie l'e-mail à l'équipe d'exploitation (Mailpit).
#   bash scripts/demo-alert.sh          # coupe sales-db et attend l'alerte
#   bash scripts/demo-alert.sh restore  # rallume la base
source "$(dirname "$0")/lib.sh"
need kubectl
DB="${DB:-sales-db}"

# Image Prometheus « distroless » (ni wget ni curl) : API lue via un port-forward
kubectl -n observability port-forward svc/kps-prometheus 19090:9090 >/dev/null 2>&1 & PF=$!
trap 'kill $PF 2>/dev/null || true' EXIT
sleep 3
alerts() { curl -s http://localhost:19090/api/v1/alerts; }

if [ "${1:-}" = "restore" ]; then
  bold "Réveil de $DB"
  kubectl -n crm-data annotate cluster "$DB" cnpg.io/hibernation=off --overwrite >/dev/null
  wait_for "$DB prête" 300 kubectl -n crm-data wait --for=condition=Ready "cluster/$DB" --timeout=5s
  exit 0
fi

bold "1. Coupure de $DB (hibernation CloudNativePG : le pod est supprimé, le PVC conservé)"
kubectl -n crm-data annotate cluster "$DB" cnpg.io/hibernation=on --overwrite >/dev/null
wait_for "pod $DB-1 supprimé" 120 bash -c "! kubectl -n crm-data get pod $DB-1"

bold "2. Effets visibles"
echo "  - readiness de sales-service en échec (la base est injoignable) : pods retirés du Service"
echo "  - Grafana « CRM · Supervision technique » : panneau « Bases PostgreSQL disponibles »"
state_of() { alerts | node -e 'let s="";process.stdin.on("data",c=>s+=c).on("end",()=>{const a=(JSON.parse(s).data.alerts||[]).filter(a=>a.labels.alertname==="CRMDatabaseDown"&&a.labels.cluster===process.argv[1]);console.log(a.length?a[0].state:"none")})' "$DB"; }
firing() { [ "$(state_of)" = "firing" ]; }
pending() { [ "$(state_of)" != "none" ]; }
wait_for "alerte CRMDatabaseDown détectée (pending)" 240 pending
wait_for "alerte CRMDatabaseDown en firing (for: 1m)" 300 firing
alerts | node -e 'let s="";process.stdin.on("data",c=>s+=c).on("end",()=>{for(const a of JSON.parse(s).data.alerts.filter(a=>a.labels.alertname==="CRMDatabaseDown"))console.log(`  [${a.state}] ${a.labels.severity} ${a.labels.cluster||""} : ${a.annotations.summary}\n  action : ${a.annotations.action}`)})'

bold "3. Notification"
kubectl -n crm-data port-forward svc/mailpit 18025:8025 >/dev/null 2>&1 & PF2=$!
mail() { curl -s "http://localhost:18025/api/v1/search?query=CRMDatabaseDown" | grep -q '"total":[1-9]'; }
wait_for "e-mail d'Alertmanager (équipe d'exploitation) reçu dans Mailpit" 300 mail
kill $PF2 2>/dev/null || true
echo "  Restaurer : bash scripts/demo-alert.sh restore"
