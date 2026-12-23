#!/usr/bin/env bash
# Génère les Secrets Kubernetes du projet et les CHIFFRE en SealedSecrets (Bitnami Sealed Secrets)
# pour pouvoir les versionner dans Git sans aucun secret en clair.
#
#   bash scripts/seal-secrets.sh            # (re)scelle avec la clé du cluster courant
#
# - Les valeurs en clair sont tirées au hasard au premier lancement et gardées dans .secrets/
#   (ignoré par Git) ; on peut les modifier à la main puis relancer le script.
# - Seul le contrôleur du cluster peut déchiffrer : la clé privée du contrôleur est sauvegardée
#   dans .secrets/sealed-secrets-key.yaml et restaurée par install-platform.sh quand le cluster
#   est recréé (sinon il faut relancer ce script et committer les nouveaux fichiers).
source "$(dirname "$0")/lib.sh"
need kubectl kubeseal openssl

SECRETS_DIR="$ROOT/.secrets"
VALUES="$SECRETS_DIR/k8s.env"
OUT="$ROOT/deploy/secrets"
mkdir -p "$SECRETS_DIR" "$OUT/crm" "$OUT/crm-data" "$OUT/observability"

rand() { openssl rand -base64 32 | tr -dc 'A-Za-z0-9' | head -c 24; }

if [ ! -f "$VALUES" ]; then
  bold "Génération des valeurs secrètes (.secrets/k8s.env)"
  {
    echo "# Valeurs EN CLAIR, locales uniquement (dossier ignoré par Git)."
    for s in AUTH CUSTOMER SALES ACTIVITY ANALYTICS; do echo "${s}_DB_PASSWORD=$(rand)"; done
    echo "REDIS_PASSWORD=$(rand)"
    echo "RABBITMQ_USER=crm"
    echo "RABBITMQ_PASSWORD=$(rand)"
    echo "CRM_ADMIN_EMAIL=admin@crm.local"
    echo "CRM_ADMIN_PASSWORD=$(rand)"
    echo "CRM_DEMO_PASSWORD=$(rand)"
    echo "GRAFANA_ADMIN_PASSWORD=$(rand)"
  } > "$VALUES"
  ok "valeurs générées"
fi
[ -f "$SECRETS_DIR/jwt-private.pem" ] || openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$SECRETS_DIR/jwt-private.pem" 2>/dev/null
set -a; . "$VALUES"; set +a

bold "Attente du contrôleur Sealed Secrets"
kubectl -n kube-system rollout status deploy/sealed-secrets-controller --timeout=180s >/dev/null
CERT="$SECRETS_DIR/sealed-secrets-cert.pem"
kubeseal --controller-namespace kube-system --controller-name sealed-secrets-controller --fetch-cert > "$CERT"
ok "certificat public récupéré"

# seal <namespace> <nom> <type> <args kubectl create secret...>
seal() {
  local ns="$1" name="$2" type="$3"; shift 3
  kubectl create secret generic "$name" -n "$ns" --type="$type" --dry-run=client -o yaml "$@" \
    | kubeseal --cert "$CERT" --format yaml > "$OUT/$ns/$name.yaml"
  echo "  - $name.yaml" >> "$OUT/$ns/kustomization.yaml"
}
for ns in crm crm-data observability; do
  printf '# Généré par scripts/seal-secrets.sh : SealedSecrets chiffrés pour la clé du cluster.\napiVersion: kustomize.config.k8s.io/v1beta1\nkind: Kustomization\nresources:\n' > "$OUT/$ns/kustomization.yaml"
done

bold "Scellement"
for s in auth customer sales activity analytics; do
  var="$(echo "$s" | tr a-z A-Z)_DB_PASSWORD"
  # Même identifiant dans crm-data (bootstrap CloudNativePG) et crm (connexion du service)
  for ns in crm-data crm; do
    seal "$ns" "$s-db-credentials" kubernetes.io/basic-auth --from-literal=username="$s" --from-literal=password="${!var}"
  done
done
for ns in crm-data crm; do
  seal "$ns" redis-credentials Opaque --from-literal=password="$REDIS_PASSWORD"
done
# Secret externe du RabbitMqCluster (spec.secretBackend.externalSecret) : l'opérateur monte
# default_user.conf dans le pod et publie aussi host/port pour les clients.
seal crm-data rabbitmq-default-user Opaque --from-literal=username="$RABBITMQ_USER" --from-literal=password="$RABBITMQ_PASSWORD" \
  --from-literal=default_user.conf="$(printf 'default_user = %s\ndefault_pass = %s\n' "$RABBITMQ_USER" "$RABBITMQ_PASSWORD")" \
  --from-literal=host=rabbitmq.crm-data.svc --from-literal=port=5672 \
  --from-literal=provider=rabbitmq --from-literal=type=rabbitmq
seal crm rabbitmq-credentials Opaque --from-literal=username="$RABBITMQ_USER" --from-literal=password="$RABBITMQ_PASSWORD"
seal crm auth-service-secrets Opaque --from-literal=admin-email="$CRM_ADMIN_EMAIL" \
  --from-literal=admin-password="$CRM_ADMIN_PASSWORD" --from-literal=demo-password="$CRM_DEMO_PASSWORD" \
  --from-file=jwt-private-key="$SECRETS_DIR/jwt-private.pem"
seal observability grafana-admin Opaque --from-literal=admin-user=admin --from-literal=admin-password="$GRAFANA_ADMIN_PASSWORD"
ok "SealedSecrets écrits dans deploy/secrets/{crm,crm-data,observability}"

bold "Sauvegarde de la clé privée du contrôleur (hors Git)"
kubectl get secret -n kube-system -l sealedsecrets.bitnami.com/sealed-secrets-key -o yaml > "$SECRETS_DIR/sealed-secrets-key.yaml"
ok ".secrets/sealed-secrets-key.yaml (à conserver précieusement, jamais dans Git)"
