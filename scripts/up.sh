#!/usr/bin/env bash
# Démarrage complet en une commande : cluster kind + plateforme + application.
# Équivalent de « make up », utilisable sans GNU Make (Git Bash sous Windows).
#
#   bash scripts/up.sh                         # profil dev (≈ 24 Go de RAM pour Docker)
#   OVERLAY=light LIGHT=1 bash scripts/up.sh   # profil léger (VM Docker de 16 Go)
#
# Durée : 25 à 40 min au premier lancement (téléchargement des images, build Java).
source "$(dirname "$0")/lib.sh"
need docker kind kubectl helm istioctl
OVERLAY="${OVERLAY:-dev}"
CLUSTER_NAME="${CLUSTER_NAME:-crm}"
SERVICES=(auth-service customer-service sales-service activity-service notification-service analytics-service frontend)

bold "1/6 Cluster kind « $CLUSTER_NAME »"
bash "$ROOT/scripts/bootstrap-cluster.sh" "$CLUSTER_NAME"

bold "2/6 Sealed Secrets + secrets chiffrés"
bash "$ROOT/scripts/install-platform.sh" sealed-secrets
bash "$ROOT/scripts/seal-secrets.sh"

bold "3/6 Plateforme (opérateurs de données, Dapr, Istio, observabilité, KEDA, Argo CD)"
LIGHT="${LIGHT:-}" bash "$ROOT/scripts/install-platform.sh"

bold "4/6 Images des services (crm/<service>:dev)"
for s in "${SERVICES[@]}"; do
  docker build -q -t "crm/$s:dev" "$ROOT/services/$s" >/dev/null && ok "$s construit"
done

bold "5/6 Chargement des images dans kind"
for s in "${SERVICES[@]}"; do kind load docker-image "crm/$s:dev" --name "$CLUSTER_NAME" >/dev/null; done
ok "images chargées"

bold "6/6 Déploiement (overlay $OVERLAY), Istio, NetworkPolicies"
kubectl apply -k "$ROOT/deploy/overlays/$OVERLAY" >/dev/null
kubectl apply -k "$ROOT/deploy/istio" >/dev/null
kubectl apply -k "$ROOT/deploy/security" >/dev/null
kubectl -n crm rollout status deploy --timeout=900s >/dev/null && ok "tous les Deployments sont prêts"

bold "CRM prêt"
echo "  CRM      : $GATEWAY_URL   (identifiants : .secrets/k8s.env)"
echo "  Consoles : bash scripts/ui.sh   (ou make ui)"
echo "  Test     : set -a; source .secrets/k8s.env; set +a; MODE=k8s bash tests/e2e/scenario.sh"
