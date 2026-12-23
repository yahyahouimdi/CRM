#!/usr/bin/env bash
# Crée le cluster kind (1 control-plane + 2 workers), installe metrics-server (requis par le HPA)
# et les namespaces du projet. Idempotent : ne recrée pas un cluster existant.
#   bash scripts/bootstrap-cluster.sh [nom-du-cluster]
#   REGISTRY_CACHE=0 bash scripts/bootstrap-cluster.sh   # sans caches d'images locaux
source "$(dirname "$0")/lib.sh"
CLUSTER="${1:-crm}"
need kind kubectl helm docker

# Caches « pull-through » (image officielle registry) sur le réseau Docker « kind » :
# <nom>=<registre amont>. Volumes Docker persistants : un « make down && make up » ne retélécharge rien.
CACHES=("docker.io=https://registry-1.docker.io" "quay.io=https://quay.io" "ghcr.io=https://ghcr.io" "registry.k8s.io=https://registry.k8s.io")
cache_name() { echo "kind-cache-${1//./-}"; }

if [ "${REGISTRY_CACHE:-1}" = "1" ]; then
  bold "Caches d'images locaux (registry:3.0.0)"
  docker network inspect kind >/dev/null 2>&1 || docker network create kind >/dev/null
  for c in "${CACHES[@]}"; do
    reg="${c%%=*}"; upstream="${c#*=}"; name="$(cache_name "$reg")"
    if [ -z "$(docker ps -q -f name="^${name}$")" ]; then
      docker rm -f "$name" >/dev/null 2>&1 || true
      docker run -d --restart=always --name "$name" --network kind \
        -e REGISTRY_PROXY_REMOTEURL="$upstream" -v "$name:/var/lib/registry" registry:3.0.0 >/dev/null
    fi
    ok "$reg -> $name"
  done
fi

bold "Cluster kind « $CLUSTER »"
if kind get clusters 2>/dev/null | grep -qx "$CLUSTER"; then
  ok "cluster déjà présent"
else
  kind create cluster --name "$CLUSTER" --config "$ROOT/infra/kind/cluster.yaml" --wait 180s
fi
kubectl config use-context "kind-$CLUSTER" >/dev/null

if [ "${REGISTRY_CACHE:-1}" = "1" ]; then
  for node in $(kind get nodes --name "$CLUSTER"); do
    for c in "${CACHES[@]}"; do
      reg="${c%%=*}"; upstream="${c#*=}"
      docker exec "$node" mkdir -p "/etc/containerd/certs.d/$reg"
      printf 'server = "%s"\n\n[host."http://%s:5000"]\n  capabilities = ["pull", "resolve"]\n' \
        "$upstream" "$(cache_name "$reg")" | docker exec -i "$node" cp /dev/stdin "/etc/containerd/certs.d/$reg/hosts.toml"
    done
  done
  ok "nœuds configurés pour passer par les caches"
fi
kubectl get nodes -o wide

bold "metrics-server (source des métriques CPU/mémoire du HPA)"
helm_repos
# --kubelet-insecure-tls : les certificats des kubelets kind sont auto-signés (cluster local uniquement)
helm upgrade --install metrics-server metrics-server/metrics-server --version "$METRICS_SERVER_CHART" \
  -n kube-system --set image.tag="$METRICS_SERVER_IMAGE_TAG" --set 'args={--kubelet-insecure-tls}' --wait >/dev/null
ok "metrics-server installé"

bold "Namespaces"
kubectl apply -f "$ROOT/deploy/namespaces/namespaces.yaml"
