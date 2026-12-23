#!/usr/bin/env bash
# Démo SHADOWING (mirroring) : chaque requête de LECTURE (GET) envoyée à sales-service v1 est
# copiée vers sales-service v2. L'utilisateur reçoit toujours la réponse de v1 ; la réponse de
# v2 est jetée par Envoy. Les écritures ne sont PAS copiées (sinon doublons en base).
#   bash scripts/demo-shadowing.sh [stop]
source "$(dirname "$0")/lib.sh"
need kubectl curl

if [ "${1:-}" = "stop" ]; then
  kubectl apply -f "$ROOT/deploy/istio/virtualservices.yaml" >/dev/null
  kubectl -n crm delete deploy sales-service-v2 --ignore-not-found >/dev/null
  ok "mirroring arrêté, v2 supprimée"; exit 0
fi

bold "Déploiement de sales-service v2"
deploy_variant "$ROOT/deploy/istio/demos/sales-service-v2.yaml" sales-service
kubectl -n crm apply -f - >/dev/null <<'YAML'
apiVersion: networking.istio.io/v1
kind: VirtualService
metadata:
  name: sales-service
  namespace: crm
spec:
  http:
    - name: sales-read-mirrored
      match: [{ method: { exact: GET } }]
      route:
        - destination: { host: sales-service, subset: v1, port: { number: 8080 } }
          headers: { response: { set: { x-crm-version: v1 } } }
      mirror: { host: sales-service, subset: v2, port: { number: 8080 } }
      mirrorPercentage: { value: 100.0 }
    - name: sales-write
      route:
        - destination: { host: sales-service, subset: v1, port: { number: 8080 } }
          headers: { response: { set: { x-crm-version: v1 } } }
YAML
ok "mirroring GET v1 -> v2 actif"
TOKEN="$(crm_login)"
V2POD="$(kubectl -n crm get pod -l app=sales-service,version=v2 -o name | head -1)"
before="$(kubectl -n crm logs "$V2POD" -c istio-proxy 2>/dev/null | grep -c '"path":"/api/v1/opportunities' || true)"
bold "20 requêtes GET /api/v1/opportunities"
count_versions 20 "$GATEWAY_URL/api/v1/opportunities?size=1" "$TOKEN"
sleep 3
after="$(kubectl -n crm logs "$V2POD" -c istio-proxy 2>/dev/null | grep -c '"path":"/api/v1/opportunities' || true)"
ok "réponses servies par v1 uniquement ; v2 a reçu $((after - before)) copies (journal d'accès Envoy de v2)"
echo "  Arrêt : $0 stop"
