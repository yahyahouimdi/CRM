#!/usr/bin/env bash
# Démo BLUE-GREEN sur le frontend : « green » (v2) est déployé à côté de « blue » (v1),
# testé en privé grâce à l'en-tête x-crm-preview: green, puis 100 % du trafic bascule
# INSTANTANÉMENT (une seule modification du VirtualService). Retour arrière tout aussi immédiat.
#   bash scripts/demo-blue-green.sh [switch|rollback]
source "$(dirname "$0")/lib.sh"
need kubectl curl

route() {  # route <subset actif>
  kubectl -n crm apply -f - >/dev/null <<YAML
apiVersion: networking.istio.io/v1
kind: VirtualService
metadata:
  name: frontend
  namespace: crm
spec:
  http:
    - name: frontend-preview         # tests internes de green avant la bascule
      match: [{ headers: { x-crm-preview: { exact: green } } }]
      route:
        - destination: { host: frontend, subset: v2, port: { number: 8080 } }
          headers: { response: { set: { x-crm-version: v2 } } }
    - name: frontend-active
      route:
        - destination: { host: frontend, subset: $1, port: { number: 8080 } }
          headers: { response: { set: { x-crm-version: $1 } } }
YAML
}

case "${1:-all}" in
  rollback) route v1; ok "trafic revenu sur blue (v1)"; exit 0 ;;
  switch) route v2; ok "trafic basculé sur green (v2)"; exit 0 ;;
esac

bold "Déploiement de green (frontend v2)"
deploy_variant "$ROOT/deploy/istio/demos/frontend-green.yaml" frontend
route v1
bold "Avant bascule : utilisateurs sur blue, testeurs sur green (en-tête x-crm-preview)"
count_versions 20 "$GATEWAY_URL/"
echo "  avec x-crm-preview: green -> $(curl -s -o "$DEVNULL" -D - -H 'x-crm-preview: green' "$GATEWAY_URL/" | tr -d '\r' | awk -F': ' 'tolower($1)=="x-crm-version"{print $2}')"
sleep "${PAUSE:-3}"
bold "Bascule instantanée vers green"
route v2; sleep 2
count_versions 20 "$GATEWAY_URL/"
ok "blue (v1) reste déployé : retour arrière immédiat avec « $0 rollback »"
