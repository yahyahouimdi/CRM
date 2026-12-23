#!/usr/bin/env bash
# Ouvre les consoles d'administration par kubectl port-forward (Ctrl+C pour tout fermer).
# Le CRM lui-même passe par l'Istio Ingress Gateway : http://localhost:9080 (aucun port-forward).
source "$(dirname "$0")/lib.sh"
need kubectl

PIDS=()
forward() { # namespace service port_local port_distant libellé
  if kubectl -n "$1" get svc "$2" >/dev/null 2>&1; then
    kubectl -n "$1" port-forward "svc/$2" "$3:$4" >/dev/null 2>&1 & PIDS+=($!)
    printf '  %-22s http://localhost:%s\n' "$5" "$3"
  else
    printf '  %-22s (non installé : svc %s/%s)\n' "$5" "$1" "$2"
  fi
}
trap 'kill "${PIDS[@]}" 2>/dev/null || true' EXIT INT TERM

bold "Consoles"
printf '  %-22s %s\n' "CRM (frontend)" "$GATEWAY_URL"
forward observability kps-grafana          3001 80    "Grafana"
forward observability kps-prometheus       9091 9090  "Prometheus"
forward observability kps-alertmanager     9093 9093  "Alertmanager"
forward istio-system  kiali                20001 20001 "Kiali"
forward observability tempo                3200 3200  "Tempo (API)"
forward argocd        argocd-server        8443 443   "Argo CD (https)"
forward crm-data      rabbitmq             15672 15672 "RabbitMQ"
forward crm-data      mailpit              8025 8025  "Mailpit"
forward dapr-system   dapr-dashboard       8088 8080  "Dapr dashboard"

bold "Identifiants (locaux, jamais commités)"
echo "  Grafana   : admin / \$GRAFANA_ADMIN_PASSWORD (.secrets/k8s.env)"
echo "  RabbitMQ  : \$RABBITMQ_USER / \$RABBITMQ_PASSWORD (.secrets/k8s.env)"
echo "  Argo CD   : admin / kubectl -n argocd get secret argocd-initial-admin-secret -o jsonpath='{.data.password}' | base64 -d"
echo "  CRM       : manager@crm.local, commercial1@crm.local / \$CRM_DEMO_PASSWORD ; admin : \$CRM_ADMIN_EMAIL"
echo; echo "Ctrl+C pour fermer les port-forwards."
wait
