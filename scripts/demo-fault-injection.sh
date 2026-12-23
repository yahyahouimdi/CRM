#!/usr/bin/env bash
# Démo INJECTION DE PANNES Istio (chaos engineering léger) :
#   1) latence : 3 s de délai sur 50 % des requêtes vers analytics-service
#   2) erreurs : 30 % de 503 sur customer-service -> les retries Istio masquent une partie des
#      erreurs, les métriques 5xx et l'alerte « taux d'erreurs » réagissent (phase 5).
#   bash scripts/demo-fault-injection.sh [delay|abort|stop]
source "$(dirname "$0")/lib.sh"
need kubectl curl
TOKEN="$(crm_login)"

delay() {
  # Route « analytics » de crm-routes (index 5) : une VirtualService séparée sur le même hôte
  # serait fusionnée APRÈS crm-routes et ne serait jamais évaluée.
  kubectl -n crm patch virtualservice crm-routes --type=json -p \
    '[{"op":"add","path":"/spec/http/5/fault","value":{"delay":{"percentage":{"value":50},"fixedDelay":"3s"}}}]' >/dev/null
  bold "Latence injectée (50 % des requêtes à +3 s) : 10 appels au tableau de bord"
  for _ in $(seq 10); do curl -s -o "$DEVNULL" -w "    %{http_code} en %{time_total}s\n" -H "Authorization: Bearer $TOKEN" "$GATEWAY_URL/api/v1/analytics/dashboard"; done
}
abort() {
  kubectl -n crm patch virtualservice customer-service --type=json -p \
    '[{"op":"add","path":"/spec/http/0/fault","value":{"abort":{"percentage":{"value":30},"httpStatus":503}}}]' >/dev/null
  bold "30 % d'erreurs 503 injectées sur customer-service : 50 appels"
  for _ in $(seq 50); do curl -s -o "$DEVNULL" -w "%{http_code}\n" -H "Authorization: Bearer $TOKEN" "$GATEWAY_URL/api/v1/customers?size=1"; done | sort | uniq -c
  echo "    (Grafana « Ressenti utilisateur » : taux de 5xx ; Kiali : arêtes en rouge)"
}
stop() {
  kubectl apply -f "$ROOT/deploy/istio/gateway.yaml" >/dev/null
  kubectl apply -f "$ROOT/deploy/istio/virtualservices.yaml" >/dev/null
  ok "pannes retirées"
}
case "${1:-all}" in
  delay) delay ;; abort) abort ;; stop) stop ;;
  all) delay; abort; stop ;;
esac
