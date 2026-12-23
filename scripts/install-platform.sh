#!/usr/bin/env bash
# Installe la plateforme sur le cluster courant, étape par étape (idempotent).
#
#   bash scripts/install-platform.sh                 # tout, dans l'ordre
#   bash scripts/install-platform.sh data dapr       # seulement certaines étapes
#   LIGHT=1 bash scripts/install-platform.sh         # profil léger (Loki/Tempo désactivés)
#
# Étapes : sealed-secrets data dapr istio observability keda argocd
#   - sealed-secrets : contrôleur Sealed Secrets (+ restauration de la clé sauvegardée)
#   - data           : opérateurs CloudNativePG, Strimzi, RabbitMQ + instances (deploy/data)
#   - dapr           : Dapr (Helm), mTLS Dapr désactivé au profit d'Istio
#   - istio          : Istio (istioctl, profil minimal + Ingress Gateway en NodePort)
#   - observability  : kube-prometheus-stack, Loki, Alloy, Tempo, Kiali, règles et dashboards
#   - keda           : KEDA (autoscaling événementiel)
#   - argocd         : Argo CD + application racine (app of apps)
source "$(dirname "$0")/lib.sh"
need kubectl helm
LIGHT="${LIGHT:-0}"
STEPS=("$@")
[ ${#STEPS[@]} -eq 0 ] && STEPS=(sealed-secrets data dapr istio observability keda argocd)

# ------------------------------------------------------------------ Sealed Secrets
step_sealed_secrets() {
  bold "Sealed Secrets $SEALED_SECRETS (kube-system)"
  local key="$ROOT/.secrets/sealed-secrets-key.yaml"
  if [ -f "$key" ]; then
    # Restaurer la clé AVANT le contrôleur : les SealedSecrets du dépôt restent déchiffrables
    kubectl apply -f "$key" >/dev/null && ok "clé privée restaurée depuis .secrets/"
  fi
  kubectl apply -f "https://github.com/bitnami-labs/sealed-secrets/releases/download/v${SEALED_SECRETS}/controller.yaml" >/dev/null
  kubectl -n kube-system rollout status deploy/sealed-secrets-controller --timeout=180s >/dev/null
  ok "contrôleur prêt"
  if [ ! -f "$key" ] || ! ls "$ROOT"/deploy/secrets/crm/*-credentials.yaml >/dev/null 2>&1; then
    warn "aucune clé sauvegardée ou aucun SealedSecret : génération et scellement"
    bash "$ROOT/scripts/seal-secrets.sh"
  fi
  kubectl apply -f "$ROOT/deploy/namespaces/namespaces.yaml" >/dev/null
  kubectl apply -k "$ROOT/deploy/secrets/observability" >/dev/null
}

# ------------------------------------------------------------------ Données
step_data() {
  bold "Opérateurs de données"
  helm upgrade --install cnpg cnpg/cloudnative-pg --version "$CNPG_CHART" -n cnpg-system --create-namespace --wait >/dev/null
  ok "CloudNativePG (chart $CNPG_CHART)"
  helm upgrade --install strimzi oci://quay.io/strimzi-helm/strimzi-kafka-operator --version "$STRIMZI_CHART" \
    -n strimzi --create-namespace --set 'watchNamespaces={crm-data}' \
    --set resources.requests.memory=256Mi --set resources.limits.memory=384Mi --wait >/dev/null
  ok "Strimzi $STRIMZI_CHART (surveille crm-data)"
  kubectl apply -f "https://github.com/cert-manager/cert-manager/releases/download/v${CERT_MANAGER}/cert-manager.yaml" >/dev/null
  kubectl -n cert-manager rollout status deploy/cert-manager-webhook --timeout=300s >/dev/null
  ok "cert-manager $CERT_MANAGER (certificats des webhooks de l'opérateur RabbitMQ)"
  wait_for "API cert-manager opérationnelle" 120 kubectl apply --dry-run=server -f "https://github.com/rabbitmq/cluster-operator/releases/download/v${RABBITMQ_OPERATOR}/cluster-operator.yml"
  kubectl apply -f "https://github.com/rabbitmq/cluster-operator/releases/download/v${RABBITMQ_OPERATOR}/cluster-operator.yml" >/dev/null
  kubectl -n rabbitmq-system rollout status deploy/rabbitmq-cluster-operator --timeout=180s >/dev/null
  ok "RabbitMQ Cluster Operator $RABBITMQ_OPERATOR"

  bold "Instances (deploy/data)"
  kubectl apply -f "$ROOT/deploy/namespaces/namespaces.yaml" >/dev/null
  kubectl apply -k "$ROOT/deploy/data"
  for db in auth customer sales activity analytics; do
    wait_for "PostgreSQL $db-db prêt" 600 kubectl -n crm-data wait cluster/$db-db --for=condition=Ready --timeout=5s
  done
  wait_for "Kafka crm-kafka prêt" 900 kubectl -n crm-data wait kafka/crm-kafka --for=condition=Ready --timeout=5s
  wait_for "RabbitMQ prêt" 600 kubectl -n crm-data wait rabbitmqcluster/rabbitmq --for=condition=AllReplicasReady --timeout=5s
  wait_for "Redis prêt" 300 kubectl -n crm-data rollout status statefulset/redis --timeout=5s
}

# ------------------------------------------------------------------ Dapr
step_dapr() {
  bold "Dapr $DAPR_CHART (dapr-system)"
  helm upgrade --install dapr dapr/dapr --version "$DAPR_CHART" -n dapr-system --create-namespace \
    -f "$ROOT/infra/helm/dapr-values.yaml" --wait >/dev/null
  ok "Dapr installé (mTLS Dapr désactivé, Istio s'en charge)"
  if [ "${DAPR_DASHBOARD:-1}" = "1" ]; then
    helm upgrade --install dapr-dashboard dapr/dapr-dashboard --version "$DAPR_DASHBOARD_CHART" -n dapr-system --wait >/dev/null 2>&1 \
      && ok "Dapr dashboard (dapr dashboard -k)" || warn "Dapr dashboard non installé"
  fi
}

# ------------------------------------------------------------------ Istio
step_istio() {
  need istioctl
  bold "Istio $ISTIO_VERSION (istio-system)"
  istioctl install -y -f "$ROOT/deploy/istio/install/istio-operator.yaml" >/dev/null
  ok "istiod + Ingress Gateway (NodePort 30080 -> http://localhost:9080)"
  kubectl apply -f "$ROOT/deploy/namespaces/namespaces.yaml" >/dev/null   # label istio-injection=enabled sur crm
}

# ------------------------------------------------------------------ Observabilité
step_observability() {
  bold "Observabilité (namespace observability)"
  kubectl apply -f "$ROOT/deploy/namespaces/namespaces.yaml" >/dev/null
  kubectl apply -k "$ROOT/deploy/secrets/observability" >/dev/null
  local light=()
  [ "$LIGHT" = "1" ] && light=(-f "$ROOT/observability/values/kube-prometheus-stack-light.yaml")
  # Dashboards versionnés -> ConfigMaps (label grafana_dashboard=1, provisionnés par le sidecar Grafana)
  kubectl apply -k "$ROOT/observability/dashboards" >/dev/null
  helm upgrade --install kps prometheus-community/kube-prometheus-stack --version "$KUBE_PROM_STACK_CHART" \
    -n observability -f "$ROOT/observability/values/kube-prometheus-stack.yaml" "${light[@]}" --wait --timeout 10m >/dev/null
  ok "kube-prometheus-stack $KUBE_PROM_STACK_CHART (Prometheus, Alertmanager, Grafana)"
  if [ "$LIGHT" != "1" ]; then
    helm upgrade --install loki grafana/loki --version "$LOKI_CHART" -n observability \
      -f "$ROOT/observability/values/loki.yaml" --wait --timeout 10m >/dev/null
    ok "Loki $LOKI_CHART (logs)"
    helm upgrade --install alloy grafana/alloy --version "$ALLOY_CHART" -n observability \
      -f "$ROOT/observability/values/alloy.yaml" --wait >/dev/null
    ok "Alloy $ALLOY_CHART (collecte des logs des pods -> Loki)"
    helm upgrade --install tempo grafana/tempo --version "$TEMPO_CHART" -n observability \
      -f "$ROOT/observability/values/tempo.yaml" --wait >/dev/null
    ok "Tempo $TEMPO_CHART (traces OTLP / Zipkin)"
  else
    warn "LIGHT=1 : Loki, Alloy et Tempo ne sont pas installés"
  fi
  helm upgrade --install kiali-server kiali/kiali-server --version "$KIALI_CHART" -n istio-system \
    -f "$ROOT/observability/values/kiali.yaml" --wait >/dev/null
  ok "Kiali $KIALI_CHART (topologie du mesh)"
  kubectl apply -k "$ROOT/observability" >/dev/null
  ok "ServiceMonitors, PodMonitors et PrometheusRules appliqués"
}

# ------------------------------------------------------------------ KEDA
step_keda() {
  bold "KEDA $KEDA_CHART (keda)"
  helm upgrade --install keda kedacore/keda --version "$KEDA_CHART" -n keda --create-namespace \
    --set prometheus.metricServer.enabled=true --set prometheus.operator.enabled=true --wait >/dev/null
  ok "KEDA installé"
}

# ------------------------------------------------------------------ Argo CD
step_argocd() {
  bold "Argo CD (chart $ARGOCD_CHART)"
  helm upgrade --install argocd argo/argo-cd --version "$ARGOCD_CHART" -n argocd --create-namespace \
    -f "$ROOT/infra/helm/argocd-values.yaml" --wait --timeout 10m >/dev/null
  ok "Argo CD installé"
  if grep -q "CHANGE-ME" "$ROOT/deploy/argocd/root-app.yaml"; then
    warn "repoURL non renseigné dans deploy/argocd/root-app.yaml : app of apps non appliquée"
    warn "(voir docs/gitops.md, ou scripts/demo-gitops-local.sh pour un dépôt Git local)"
  else
    kubectl apply -f "$ROOT/deploy/argocd/root-app.yaml" >/dev/null
    ok "application racine (app of apps) appliquée"
  fi
}

helm_repos
for s in "${STEPS[@]}"; do
  case "$s" in
    sealed-secrets) step_sealed_secrets ;;
    data) step_data ;;
    dapr) step_dapr ;;
    istio) step_istio ;;
    observability) step_observability ;;
    keda) step_keda ;;
    argocd) step_argocd ;;
    *) die "étape inconnue : $s" ;;
  esac
done
bold "Plateforme prête : ${STEPS[*]}"
