#!/usr/bin/env bash
# GitOps sans GitHub : un serveur Git minimal tourne DANS le cluster (image Argo CD, qui
# contient git), on y pousse ce dépôt, puis Argo CD suit ce serveur (app of apps).
# Utile pour la soutenance hors ligne ; avec GitHub, remplacer CHANGE-ME dans
# deploy/argocd/ (voir docs/gitops.md).
#
#   bash scripts/demo-gitops-local.sh          # serveur Git + push + app of apps
#   bash scripts/demo-gitops-local.sh push     # repousse l'état local (après un commit)
#   bash scripts/demo-gitops-local.sh change   # commit « nouvelle version » (annotation du frontend) + push
#   bash scripts/demo-gitops-local.sh revert   # git revert du dernier commit poussé + push (rollback GitOps)
#   OVERLAY=light bash scripts/demo-gitops-local.sh   # crm-app suit deploy/overlays/light (défaut : dev)
source "$(dirname "$0")/lib.sh"
need kubectl git
ARGOCD_IMAGE="quay.io/argoproj/argocd:v3.6.7"   # contient git : aucune image de plus à télécharger
REPO_IN_CLUSTER="git://git-server.argocd.svc.cluster.local/crm-cloud-native.git"
WORK="$ROOT/.secrets/gitops-local"              # clone de travail (ignoré par Git)
OVERLAY="${OVERLAY:-dev}"                       # overlay suivi par crm-app (dev | light | prod)

server() {
  bold "Serveur Git dans le cluster (argocd/git-server, protocole git://)"
  kubectl apply -f - >/dev/null <<EOF
apiVersion: apps/v1
kind: Deployment
metadata: { name: git-server, namespace: argocd, labels: { app: git-server } }
spec:
  replicas: 1
  selector: { matchLabels: { app: git-server } }
  template:
    metadata: { labels: { app: git-server } }
    spec:
      securityContext: { runAsNonRoot: true, runAsUser: 999, seccompProfile: { type: RuntimeDefault } }
      containers:
        - name: git
          image: $ARGOCD_IMAGE
          command: [sh, -c]
          args:
            - git init -q --bare -b main /repos/crm-cloud-native.git &&
              exec git daemon --reuseaddr --export-all --enable=receive-pack --base-path=/repos /repos
          ports: [{ name: git, containerPort: 9418 }]
          resources: { requests: { cpu: 10m, memory: 32Mi }, limits: { memory: 128Mi } }
          securityContext: { allowPrivilegeEscalation: false, readOnlyRootFilesystem: true, capabilities: { drop: [ALL] } }
          volumeMounts: [{ name: repos, mountPath: /repos }, { name: tmp, mountPath: /tmp }]
      volumes: [{ name: repos, emptyDir: {} }, { name: tmp, emptyDir: {} }]
---
apiVersion: v1
kind: Service
metadata: { name: git-server, namespace: argocd }
spec:
  selector: { app: git-server }
  ports: [{ name: git, port: 9418, targetPort: 9418 }]
EOF
  kubectl -n argocd rollout status deploy/git-server --timeout=180s >/dev/null
  ok "git-server prêt"
}

# Envoi au serveur : bundle Git transmis par « kubectl exec -i » puis fetch dans le dépôt nu.
# (Un git push à travers kubectl port-forward se bloque sous Windows / Git Bash.)
send_to_server() {
  (cd "$WORK" && git bundle create - main 2>/dev/null) | kubectl -n argocd exec -i deploy/git-server -- sh -c \
    'cat > /tmp/push.bundle && git --git-dir=/repos/crm-cloud-native.git fetch -q --force /tmp/push.bundle main:main && rm /tmp/push.bundle'
}

push() {
  bold "Push de l'état du dépôt vers le serveur Git du cluster"
  # Clone de travail : les repoURL CHANGE-ME y sont remplacés par l'adresse interne
  rm -rf "$WORK"; git clone -q "$ROOT" "$WORK"
  (cd "$WORK" && git checkout -q -B main \
    && grep -rl "https://github.com/CHANGE-ME/crm-cloud-native.git" deploy/argocd | xargs sed -i "s#https://github.com/CHANGE-ME/crm-cloud-native.git#$REPO_IN_CLUSTER#" \
    && sed -i "s#path: deploy/overlays/dev#path: deploy/overlays/$OVERLAY#" deploy/argocd/apps/crm-app.yaml \
    && git -c user.name=demo -c user.email=demo@crm.local commit -qam "chore(gitops): dépôt local pour la démo Argo CD" )
  send_to_server
  ok "branche main poussée ($(cd "$WORK" && git rev-parse --short HEAD))"
}

case "${1:-all}" in
  all)
    kubectl get ns argocd >/dev/null 2>&1 || die "Argo CD absent : bash scripts/install-platform.sh argocd"
    server; push
    bold "Application racine (app of apps) -> $REPO_IN_CLUSTER"
    sed "s#https://github.com/CHANGE-ME/crm-cloud-native.git#$REPO_IN_CLUSTER#" "$ROOT/deploy/argocd/root-app.yaml" | kubectl apply -f - >/dev/null
    wait_for "applications enfants créées" 180 bash -c "[ \$(kubectl -n argocd get applications --no-headers | wc -l) -ge 6 ]"
    wait_for "crm-app Synced" 600 bash -c "kubectl -n argocd get application crm-app -o jsonpath='{.status.sync.status}' | grep -q Synced"
    kubectl -n argocd get applications
    echo "  UI : make ui -> http://localhost:8443 (admin / secret argocd-initial-admin-secret)"
    ;;
  push) push ;;
  change)
    [ -d "$WORK" ] || die "lancer d'abord : bash scripts/demo-gitops-local.sh"
    bold "Nouvelle version par Git : annotation demo-version sur le pod template du frontend"
    version="v$(date +%H%M%S)"
    (cd "$WORK" && f="deploy/overlays/$OVERLAY/kustomization.yaml" \
      && { grep -q '^patches:' "$f" || echo "patches:" >> "$f"; } \
      && cat >> "$f" <<EOP
  - target: { kind: Deployment, name: frontend }
    patch: |-
      - op: add
        path: /spec/template/metadata/annotations/crm.enit.tn~1demo-version
        value: "$version"
EOP
    git -c user.name=demo -c user.email=demo@crm.local commit -qam "feat(frontend): version $version (démo GitOps)" && git log --oneline -2)
    send_to_server
    ok "commit poussé : Argo CD détecte la différence (1 à 2 min : cycle de réconciliation de 60 s + gigue) puis fait un rolling update du frontend"
    echo "  Suivre : kubectl -n argocd get application crm-app -w ; kubectl -n crm rollout status deploy/frontend"
    ;;
  revert)
    [ -d "$WORK" ] || die "lancer d'abord : bash scripts/demo-gitops-local.sh"
    bold "Rollback GitOps : git revert HEAD"
    (cd "$WORK" && git -c user.name=demo -c user.email=demo@crm.local revert --no-edit HEAD >/dev/null && git log --oneline -3)
    send_to_server
    ok "revert poussé : Argo CD revient à l'état précédent au prochain cycle (1 à 2 min : cycle de réconciliation de 60 s + gigue)"
    ;;
  *) die "usage : $0 [all|push|revert]" ;;
esac
