#!/usr/bin/env bash
# Démo GitOps (Argo CD, selfHeal) : une modification manuelle faite avec kubectl est
# détectée comme une dérive (OutOfSync) puis annulée automatiquement : Git fait foi.
# Prérequis : app of apps active (scripts/demo-gitops-local.sh ou dépôt GitHub).
source "$(dirname "$0")/lib.sh"
need kubectl
DEPLOY="${DEPLOY:-customer-service}"

kubectl -n argocd get application crm-app >/dev/null 2>&1 || die "Application crm-app absente (scripts/demo-gitops-local.sh)"
image() { kubectl -n crm get deploy "$DEPLOY" -o jsonpath='{.spec.template.spec.containers[?(@.name=="'$DEPLOY'")].image}'; }
BEFORE="$(image)"

bold "1. Dérive manuelle : image de $DEPLOY remplacée à la main (nginx:1.0, inexistante pour ce service)"
kubectl -n crm set image "deploy/$DEPLOY" "$DEPLOY=nginx:1.0" >/dev/null
echo "  image actuelle : $(image)"

bold "2. Argo CD détecte la dérive et la corrige (selfHeal)"
wait_for "image restaurée depuis Git ($BEFORE)" 180 bash -c "[ \"\$(kubectl -n crm get deploy $DEPLOY -o jsonpath='{.spec.template.spec.containers[?(@.name==\"$DEPLOY\")].image}')\" = '$BEFORE' ]"
kubectl -n argocd get application crm-app -o jsonpath='  crm-app : {.status.sync.status} / {.status.health.status}{"\n"}'
kubectl -n crm rollout status "deploy/$DEPLOY" --timeout=300s >/dev/null && ok "rollout terminé, aucune intervention humaine"
echo "  Historique : UI Argo CD -> crm-app -> History and rollback"
