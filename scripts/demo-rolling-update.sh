#!/usr/bin/env bash
# Démo ROLLING UPDATE natif Kubernetes puis ROLLBACK (kubectl rollout undo).
# Stratégie du Deployment : maxSurge=1, maxUnavailable=0 -> les pods sont remplacés un par un,
# un nouveau pod ne reçoit du trafic qu'une fois sa readinessProbe OK : zéro interruption.
#   bash scripts/demo-rolling-update.sh [deployment]
source "$(dirname "$0")/lib.sh"
DEP="${1:-customer-service}"
need kubectl

bold "État initial de $DEP"
kubectl -n crm rollout history deploy "$DEP" | tail -3
kubectl -n crm get pods -l app="$DEP" -o wide

bold "Mise à jour : nouvelle révision (variable DEMO_REVISION, équivalent d'un nouveau tag d'image)"
TOKEN="$(crm_login 2>/dev/null || true)"
errors=0; total=0
CODES="$(mktemp)"
( set +e; while true; do curl -s -o "$DEVNULL" -w "%{http_code}\n" -H "Authorization: Bearer $TOKEN" "$GATEWAY_URL/api/v1/customers?size=1"; sleep 0.2; done ) > "$CODES" 2>/dev/null &
LOAD=$!
kubectl -n crm set env deploy/"$DEP" DEMO_REVISION="$(date +%s)" >/dev/null
kubectl -n crm annotate deploy/"$DEP" kubernetes.io/change-cause="démo rolling update $(date +%H:%M:%S)" --overwrite >/dev/null
kubectl -n crm rollout status deploy/"$DEP" --timeout=300s
kill $LOAD 2>/dev/null || true
total=$(wc -l < "$CODES"); errors=$(grep -vc '^200$' "$CODES" || true)
ok "pendant la mise à jour : $total requêtes, $errors en erreur (attendu : 0)"
kubectl -n crm rollout history deploy "$DEP" | tail -3

bold "Rollback : kubectl rollout undo"
kubectl -n crm rollout undo deploy/"$DEP"
kubectl -n crm rollout status deploy/"$DEP" --timeout=300s
kubectl -n crm rollout history deploy "$DEP" | tail -3
ok "révision précédente restaurée (ReplicaSet réutilisé, aucun rebuild)"
