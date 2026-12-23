#!/usr/bin/env bash
# Démo CANARY Istio sur customer-service : 90/10 -> 50/50 -> 100 % v2 (ou retour arrière).
# Le partage est fait par les poids du VirtualService : indépendant du nombre de pods.
#   bash scripts/demo-canary.sh            # déroulé complet
#   bash scripts/demo-canary.sh rollback   # tout le trafic revient sur v1, v2 supprimée
source "$(dirname "$0")/lib.sh"
need kubectl curl
N="${N:-200}"

if [ "${1:-}" = "rollback" ]; then
  vs_weights 100 0; kubectl -n crm delete deploy customer-service-v2 --ignore-not-found >/dev/null
  ok "100 % du trafic sur v1, v2 supprimée"; exit 0
fi

bold "Déploiement de customer-service v2 (1 pod, label version=v2)"
deploy_variant "$ROOT/deploy/istio/demos/customer-service-v2.yaml" customer-service
TOKEN="$(crm_login)"
URL="$GATEWAY_URL/api/v1/customers?size=1"

for w in "90 10" "50 50" "0 100"; do
  set -- $w
  bold "Poids v1=$1 % / v2=$2 % ($N requêtes)"
  vs_weights "$1" "$2"; sleep 3
  count_versions "$N" "$URL" "$TOKEN"
  [ "$2" != "100" ] && { echo "    (Kiali : Graph > Versioned app graph, onglet Traffic Distribution)"; sleep "${PAUSE:-5}"; }
done
ok "canary terminé : v2 reçoit 100 % du trafic"
echo "  Pour finaliser : promouvoir l'image v2 dans le Deployment v1 (CI/GitOps), puis « $0 rollback »."
