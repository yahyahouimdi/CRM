#!/usr/bin/env bash
# Lance le test de charge k6 (conteneur grafana/k6) contre l'Istio Ingress Gateway et affiche
# en parallèle l'évolution des HPA / ScaledObjects (scale-out puis scale-in).
#   bash scripts/load-test.sh            # ~7 min
#   SCALE=0.5 bash scripts/load-test.sh  # version courte
source "$(dirname "$0")/lib.sh"
need docker kubectl
: "${CRM_DEMO_PASSWORD:?CRM_DEMO_PASSWORD absent (.secrets/k8s.env)}"

bold "Autoscalers avant le test"
kubectl -n crm get hpa
( while sleep 15; do
    printf '\n[%s] ' "$(date +%H:%M:%S)"
    kubectl -n crm get hpa --no-headers 2>/dev/null | awk '{printf "%s=%s ", $1, $(NF-1)}'
  done ) &
WATCH=$!
trap 'kill $WATCH 2>/dev/null || true' EXIT

bold "k6 (grafana/k6:2.4.0) -> $GATEWAY_URL"
docker run --rm -i -v "$ROOT/tests/load:/scripts:ro" \
  -e BASE_URL="${K6_BASE_URL:-http://host.docker.internal:9080}" -e CRM_DEMO_PASSWORD -e SCALE="${SCALE:-1}" \
  -e READ_VUS -e WRITE_VUS grafana/k6:2.4.0 run --summary-trend-stats "avg,p(50),p(95),p(99)" /scripts/crm-load.js
kill $WATCH 2>/dev/null || true

bold "Autoscalers après le test (le scale-in continue pendant ~2 min de stabilisation)"
kubectl -n crm get hpa
echo "  Dashboard Grafana « CRM · Supervision technique » : panneau Autoscaling (HPA)."
