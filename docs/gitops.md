# CI/CD et GitOps

Phase 7. La **CI** (GitHub Actions) construit, teste, scanne et publie les images ; le
**CD** est fait par **Argo CD** v3.6.7 en mode **pull** : il tourne dans le cluster et
applique ce que contient Git. La CI n'a aucun identifiant du cluster (ADR 0005).

```
développeur ──push──▶ GitHub ──▶ GitHub Actions : lint → tests → build → Trivy → push GHCR
                                      │
                                      └─commit « chore(gitops) » : nouveau tag dans deploy/overlays/dev
                                                                         │
cluster kind ◀──sync (pull, toutes les 60 s)── Argo CD ◀──lit Git─────────┘
```

## 1. Intégration continue (`.github/workflows/`)

| Workflow | Déclenchement | Étapes |
|---|---|---|
| `ci-<service>.yml` (×7) | push / PR touchant `services/<service>/**` (monorepo : seul le service modifié est reconstruit) | appelle `_service.yml` |
| `_service.yml` (réutilisable) | – | **lint-test** : hadolint ; Java : Checkstyle + SpotBugs + JUnit/Testcontainers + JaCoCo ≥ 70 % ; Python : ruff + bandit + pytest (≥ 70 %) ; frontend : ESLint + Vitest + build. **image** : build Buildx (cache GHA), **Trivy** (échec si CVE CRITICAL corrigeable), rapport SARIF dans l'onglet Security, push GHCR avec tag = SHA court (immuable). **gitops** : `kustomize edit set image` dans `deploy/overlays/dev`, commit `[skip ci]` |
| `manifests.yml` | push / PR touchant `deploy/`, `dapr/`, `observability/` | `kustomize build` de chaque overlay et couche, **kubeconform** (schémas + CRD), **Trivy config** (misconfigurations CRITICAL), **Trivy secret** (secret en clair dans le dépôt) |

Toutes les actions sont épinglées à une version exacte. Le push vers GHCR utilise le
`GITHUB_TOKEN` éphémère (permission `packages: write`) : aucun secret à stocker.

## 2. Déploiement continu : Argo CD, app of apps

```bash
bash scripts/install-platform.sh argocd       # chart argo-cd 10.20.13
kubectl apply -f deploy/argocd/root-app.yaml  # seul objet appliqué à la main
```

`deploy/argocd/root-app.yaml` (application racine) pointe vers `deploy/argocd/apps/`, qui
contient les applications enfants :

| Application | Chemin Git | Vague de synchro | Remarque |
|---|---|---|---|
| `crm-data` | `deploy/data` | 0 | instances PostgreSQL, Kafka, RabbitMQ, Redis (les opérateurs sont installés par Helm) |
| `crm-app` | `deploy/overlays/dev` | 1 | 7 Deployments, composants Dapr, HPA/KEDA ; `ignoreDifferences` sur `spec.replicas` (piloté par l'autoscaling) |
| `crm-istio` | `deploy/istio` | 2 | mTLS, JWT, AuthorizationPolicies, routage ; `ignoreDifferences` sur `VirtualService /spec/http` (poids modifiés par les démos canary) |
| `crm-security` | `deploy/security` | 3 | NetworkPolicies |
| `crm-observability` | `observability` | 1 | ServiceMonitors, PrometheusRules |
| `crm-dashboards` | `observability/dashboards` | 1 | dashboards Grafana (ConfigMaps) |

Chaque application : `automated: { prune: true, selfHeal: true }`, réessais avec backoff.

### Choisir le dépôt suivi

- **GitHub** : remplacer `CHANGE-ME` par le propriétaire du dépôt dans
  `deploy/argocd/root-app.yaml` et `deploy/argocd/apps/*.yaml`, pousser, puis
  `bash scripts/install-platform.sh argocd` applique la racine.
- **Hors ligne (soutenance)** : `OVERLAY=light bash scripts/demo-gitops-local.sh` démarre
  un serveur Git (`git daemon`, image Argo CD) dans le namespace `argocd`, y envoie un
  clone de ce dépôt (`repoURL` réécrits, `crm-app` pointé sur l'overlay choisi), puis
  applique l'application racine. L'envoi passe par un `git bundle` transmis avec
  `kubectl exec -i` : un `git push` à travers `kubectl port-forward` se bloque sous
  Windows. Seul l'état **commité** est envoyé.

## 3. Démos

Résultat vérifié en local (2026-12-23) : 7 Applications `Synced` / `Healthy` (`crm-root`,
`crm-app`, `crm-data`, `crm-istio`, `crm-security`, `crm-observability`,
`crm-dashboards`). Une modification de Git n'est vue qu'au cycle de réconciliation suivant
(`timeout.reconciliation: 60s` + gigue) ; une dérive dans le cluster est corrigée presque
immédiatement.

| Démo | Commande | Ce qu'on observe |
|---|---|---|
| Nouvelle version par Git | GitHub : modifier `services/customer-service`, commit, push. Local : `OVERLAY=light bash scripts/demo-gitops-local.sh change` | CI verte → commit `chore(gitops)` → Argo CD `OutOfSync` puis `Synced`, rolling update (mesuré en local : 2 min) |
| Self-heal | `bash scripts/demo-selfheal.sh` | `kubectl set image` manuel → dérive détectée → image de Git restaurée sans intervention (mesuré : 2 s, Argo CD surveille les ressources) |
| Rollback par Git | `git revert <commit>` + push (local : `OVERLAY=light bash scripts/demo-gitops-local.sh revert`) | Argo CD revient à la version précédente (mesuré : 2 min) ; l'historique Git **est** le journal des déploiements |
| Prune | supprimer un manifest de Git | la ressource disparaît du cluster |

## 4. Secrets : Sealed Secrets

Les mots de passe ne sont **jamais** dans Git en clair (ADR 0008) :

1. `scripts/seal-secrets.sh` génère des valeurs aléatoires dans `.secrets/k8s.env`
   (ignoré par Git) ;
2. il les chiffre avec la **clé publique** du contrôleur Sealed Secrets (`kubeseal`) →
   `deploy/secrets/<namespace>/*.yaml` (objets `SealedSecret`, commités) ;
3. dans le cluster, seul le contrôleur (clé privée) les déchiffre en `Secret`.

La clé privée du contrôleur est sauvegardée hors Git (`.secrets/sealed-secrets-key.yaml`)
pour pouvoir recréer le cluster sans resceller. La CI vérifie en plus, avec
`trivy fs --scanners secret`, qu'aucun secret en clair n'est commité.

## 5. Push vs pull

| | Push (CI qui fait `kubectl apply`) | Pull (Argo CD, retenu) |
|---|---|---|
| Accès au cluster | la CI détient un kubeconfig (secret sensible hors du cluster) | aucun : Argo CD est dans le cluster |
| Dérive (modification manuelle) | non détectée | détectée et corrigée (selfHeal) |
| Source de vérité | le dernier pipeline exécuté | Git, à tout instant |
| Rollback | relancer un ancien pipeline | `git revert` |
| Audit | logs de CI | historique Git + historique Argo CD |
| Multi-clusters | un pipeline par cluster | chaque cluster tire sa configuration |

## Lien avec le cours

- **DevOps / CI-CD** : intégration continue (tests, qualité, sécurité) et livraison
  continue automatisées, image immuable par commit.
- **GitOps** : Git comme source unique de vérité, réconciliation continue, self-heal,
  rollback par `git revert` ; modèle pull comparé au push.
- **DevSecOps** : scans Trivy (images, manifests, secrets), SAST (SpotBugs, bandit),
  hadolint, Sealed Secrets, permissions minimales du `GITHUB_TOKEN`.
- **Infrastructure as Code** : Kustomize, Helm, Applications Argo CD déclaratives.
