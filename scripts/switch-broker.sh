#!/usr/bin/env bash
# Démo de l'ABSTRACTION Dapr : change le broker des commandes de notification
# (composant Pub/Sub « crm-notifications ») SANS reconstruire ni modifier le code.
#
#   bash scripts/switch-broker.sh <rabbitmq|redis|aws-sqs> [--compose|--k8s|--gitops]
#
#   --k8s (défaut) : applique dapr/kubernetes/brokers/pubsub-<broker>.yaml dans le namespace crm
#                    et redémarre notification-service (le sidecar relit ses composants)
#   --compose      : NOTIFICATIONS_BROKER=<broker> dans .env, puis recréation du sidecar Dapr
#   --gitops       : modifie la ligne du broker dans dapr/kustomization.yaml ; il reste à
#                    committer/pousser : Argo CD applique (un kubectl apply manuel serait
#                    annulé par le self-heal d'Argo CD)
source "$(dirname "$0")/lib.sh"
BROKER="${1:-}"; MODE="${2:---k8s}"
case "$BROKER" in rabbitmq|redis|aws-sqs) ;; *) die "usage : $0 <rabbitmq|redis|aws-sqs> [--compose|--k8s|--gitops]" ;; esac

case "$MODE" in
  --compose)
    need docker
    bold "Docker Compose : crm-notifications -> $BROKER"
    if grep -q '^NOTIFICATIONS_BROKER=' "$ROOT/.env"; then
      sed -i "s/^NOTIFICATIONS_BROKER=.*/NOTIFICATIONS_BROKER=$BROKER/" "$ROOT/.env"
    else
      echo "NOTIFICATIONS_BROKER=$BROKER" >> "$ROOT/.env"
    fi
    (cd "$ROOT" && docker compose up -d --force-recreate notification-service-dapr)
    ok "sidecar recréé avec dapr/components/pubsub-$BROKER.yaml (même image notification-service)"
    ;;
  --k8s)
    need kubectl
    file="$ROOT/dapr/kubernetes/brokers/pubsub-$BROKER.yaml"
    if [ "$BROKER" = "aws-sqs" ] && ! kubectl -n crm get secret aws-credentials >/dev/null 2>&1; then
      die "Secret aws-credentials absent dans crm (voir l'en-tête de $file)"
    fi
    bold "Kubernetes : crm-notifications -> $BROKER"
    kubectl -n crm apply -f "$file"
    kubectl -n crm rollout restart deploy/notification-service >/dev/null
    kubectl -n crm rollout status deploy/notification-service --timeout=300s
    ok "composant remplacé, image et code inchangés"
    kubectl -n crm get components.dapr.io crm-notifications -o jsonpath='  type actif : {.spec.type}{"\n"}'
    warn "si Argo CD gère le namespace, utiliser --gitops (sinon le self-heal rétablit Git)"
    ;;
  --gitops)
    bold "GitOps : dapr/kustomization.yaml -> pubsub-$BROKER.yaml"
    sed -i -E "s#kubernetes/brokers/pubsub-[a-z-]+\.yaml#kubernetes/brokers/pubsub-$BROKER.yaml#" "$ROOT/dapr/kustomization.yaml"
    grep -n "brokers/" "$ROOT/dapr/kustomization.yaml"
    echo "  Étape suivante : git commit -am \"feat(dapr): notifications sur $BROKER\" && git push"
    echo "  puis : kubectl -n crm rollout restart deploy/notification-service"
    ;;
  *) die "mode inconnu : $MODE" ;;
esac
