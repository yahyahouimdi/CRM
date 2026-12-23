#!/usr/bin/env bash
# Fonctions communes aux scripts (affichage, attente, versions épinglées).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && { pwd -W 2>/dev/null || pwd; })"  # C:/... sous Git Bash : lisible par les .exe
export MSYS_NO_PATHCONV=1   # Git Bash sous Windows : ne pas réécrire les chemins /xxx passés à kubectl
# curl.exe (natif Windows) ne sait pas écrire dans /dev/null sans conversion de chemin (code 23)
case "$(uname -s)" in MINGW*|MSYS*) DEVNULL=NUL ;; *) DEVNULL=/dev/null ;; esac

# Versions épinglées (vérifiées le 2026-12-23, cf. CLAUDE.md)
KIND_NODE_IMAGE="kindest/node:v1.36.4"
METRICS_SERVER_CHART="3.14.0";    METRICS_SERVER_IMAGE_TAG="v0.9.2"
CNPG_CHART="0.30.0"               # opérateur CloudNativePG 1.31.0
STRIMZI_CHART="1.4.0"             # Strimzi 1.4.0, Kafka 4.4.0 (KRaft)
RABBITMQ_OPERATOR="2.23.3"        # exige cert-manager (certificats de ses webhooks)
CERT_MANAGER="1.22.0"
SEALED_SECRETS="0.41.2"
DAPR_CHART="1.19.3"; DAPR_DASHBOARD_CHART="0.15.0"
ISTIO_VERSION="1.32.2"
KUBE_PROM_STACK_CHART="96.9.4"
LOKI_CHART="7.7.0"; TEMPO_CHART="1.24.4"; ALLOY_CHART="1.17.0"; KIALI_CHART="2.36.1"
KEDA_CHART="2.21.2"
ARGOCD_CHART="10.20.13"           # Argo CD v3.6.7

bold()  { printf '\n\033[1m▶ %s\033[0m\n' "$*"; }
ok()    { printf '  \033[32m✔ %s\033[0m\n' "$*"; }
warn()  { printf '  \033[33m! %s\033[0m\n' "$*"; }
die()   { printf '  \033[31m✘ %s\033[0m\n' "$*" >&2; exit 1; }
need()  { for c in "$@"; do command -v "$c" >/dev/null 2>&1 || die "commande manquante : $c"; done; }

helm_repos() {
  helm repo add cnpg https://cloudnative-pg.github.io/charts >/dev/null
  helm repo add dapr https://dapr.github.io/helm-charts >/dev/null
  helm repo add prometheus-community https://prometheus-community.github.io/helm-charts >/dev/null
  helm repo add grafana https://grafana.github.io/helm-charts >/dev/null
  helm repo add kiali https://kiali.org/helm-charts >/dev/null
  helm repo add kedacore https://kedacore.github.io/charts >/dev/null
  helm repo add argo https://argoproj.github.io/argo-helm >/dev/null
  helm repo add metrics-server https://kubernetes-sigs.github.io/metrics-server/ >/dev/null
  helm repo update >/dev/null
}

# wait_for <description> <timeout_s> <commande...> : réessaie toutes les 5 s
wait_for() {
  local desc="$1" timeout="$2"; shift 2; local t=0
  until "$@" >/dev/null 2>&1; do
    t=$((t + 5)); [ "$t" -ge "$timeout" ] && die "$desc : délai de ${timeout}s dépassé"; sleep 5
  done
  ok "$desc"
}

# ------------------------------------------------------------------ démos (phases 2+)
GATEWAY_URL="${GATEWAY_URL:-http://localhost:9080}"   # Istio Ingress Gateway (NodePort 30080 publié par kind)
[ -f "$ROOT/.secrets/k8s.env" ] && { set -a; . "$ROOT/.secrets/k8s.env"; set +a; }

# json <expression JS sur d> : lecture JSON sans jq (Node.js)
json() { node -e 'let s="";process.stdin.on("data",c=>s+=c).on("end",()=>{const d=JSON.parse(s);const v=eval(process.argv[1]);console.log(typeof v==="object"?JSON.stringify(v):v)})' "$1"; }

# crm_login [email] : affiche un JWT (compte de démo par défaut)
crm_login() {
  local email="${1:-manager@crm.local}" pwd="${CRM_DEMO_PASSWORD:?CRM_DEMO_PASSWORD absent (.secrets/k8s.env)}"
  [ "$email" = "${CRM_ADMIN_EMAIL:-admin@crm.local}" ] && pwd="$CRM_ADMIN_PASSWORD"
  curl -sf -X POST "$GATEWAY_URL/api/v1/auth/login" -H "Content-Type: application/json" \
    -d "{\"email\":\"$email\",\"password\":\"$pwd\"}" | json d.accessToken
}

# count_versions <n> <url> [token] : envoie n requêtes et compte l'en-tête x-crm-version
count_versions() {
  local n="$1" url="$2" token="${3:-}" auth=() v
  [ -n "$token" ] && auth=(-H "Authorization: Bearer $token")
  for _ in $(seq "$n"); do
    v="$(curl -s -o "$DEVNULL" -D - "${auth[@]}" "$url" 2>/dev/null | tr -d '\r' | awk -F': ' 'tolower($1)=="x-crm-version"{print $2}' || true)"
    echo "${v:-erreur}"     # requête sans réponse ou sans en-tête : comptée à part
  done | sort | uniq -c | awk '{printf "    %-3s : %3d requêtes (%d %%)\n", $2, $1, $1*100/'"$n"'}'
}

# vs_weights <v1> <v2> : poids du canary customer-service
vs_weights() {
  kubectl -n crm patch virtualservice customer-service --type=json -p \
    "[{\"op\":\"replace\",\"path\":\"/spec/http/0/route/0/weight\",\"value\":$1},{\"op\":\"replace\",\"path\":\"/spec/http/0/route/1/weight\",\"value\":$2}]" >/dev/null
}

# deploy_variant <fichier> <deployment v1> : déploie une version v2 avec l'image de v1 (ou $IMAGE)
deploy_variant() {
  local file="$1" v1="$2" image
  image="${IMAGE:-$(kubectl -n crm get deploy "$v1" -o jsonpath='{.spec.template.spec.containers[0].image}')}"
  sed "s#image: crm/[a-z-]*:dev#image: $image#" "$file" | kubectl apply -f - >/dev/null
  kubectl -n crm rollout status deploy "$(basename "$file" .yaml)" --timeout=300s >/dev/null
  ok "$(basename "$file" .yaml) prêt (image $image)"
}
