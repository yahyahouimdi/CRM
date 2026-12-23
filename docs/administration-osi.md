# Administration du CRM selon le modèle OSI

Le modèle de gestion de réseau OSI répartit l'administration en grandes activités. Le cours
en retient cinq : **maintenance**, **exploitation**, **supervision**, **planification** et
**sécurité**. Ce document range chaque tâche d'administration du projet dans l'une
d'elles, avec l'outil, le fichier et la commande correspondants.

## Vue d'ensemble

| Activité | Question à laquelle elle répond | Outils du projet |
|---|---|---|
| Maintenance | Comment corriger, mettre à jour, revenir en arrière sans interruption ? | rolling update, canary, blue-green, `git revert`, opérateurs (CNPG, Strimzi) |
| Exploitation | Comment faire fonctionner le service au quotidien ? | `make up`, Argo CD, Kustomize, scripts, sondes, PDB |
| Supervision | Le service fonctionne-t-il, et qui doit agir s'il ne fonctionne pas ? | Prometheus, Grafana, Alertmanager, Loki, Tempo, Kiali |
| Planification | De quelles ressources aura-t-on besoin demain ? | requests/limits, HPA, KEDA, tests k6, PromQL `predict_linear` |
| Sécurité | Qui accède à quoi, et peut-on le prouver ? | mTLS Istio + Dapr, JWT, AuthorizationPolicy, NetworkPolicy, Sealed Secrets, Trivy, RGPD |

## 1. Maintenance

Maintenance **corrective** (réparer) et **évolutive** (mettre à jour), sans arrêter le CRM.

| Tâche | Comment | Fichiers / commande |
|---|---|---|
| Mise à jour sans interruption | rolling update (`maxUnavailable: 0`, `maxSurge: 1`), readiness probes | `deploy/base/*/deployment.yaml` ; `bash scripts/demo-rolling-update.sh` (63 requêtes, 0 erreur) |
| Mise à jour à risque maîtrisé | canary 90/10 → 50/50 → 100 ; blue-green ; shadowing | `deploy/istio/demos/`, `scripts/demo-canary.sh`, `demo-blue-green.sh`, `demo-shadowing.sh` |
| Retour arrière | `kubectl rollout undo` ; en GitOps, `git revert` (l'historique Git est le journal des déploiements) | `bash scripts/demo-gitops-local.sh revert` |
| Correction de dérive | Argo CD `selfHeal` restaure l'état de Git | `bash scripts/demo-selfheal.sh` (corrigé en 2 s) |
| Évolution des schémas | migrations versionnées Flyway / Alembic, appliquées au démarrage | `services/*/src/main/resources/db/migration`, `services/*/alembic/versions` |
| Maintenance des données | sauvegarde, bascule et mise à jour mineure de PostgreSQL gérées par l'opérateur CloudNativePG ; Kafka par Strimzi | `deploy/data/` |
| Mises à jour de dépendances | versions épinglées, vérifiées à chaque phase ; scan Trivy en CI | `CLAUDE.md` (« Versions épinglées »), `.github/workflows/_service.yml` |

## 2. Exploitation

Faire tourner le service au quotidien, de façon reproductible.

| Tâche | Comment | Fichiers / commande |
|---|---|---|
| Installation complète | une commande : cluster kind, plateforme, application | `make up` ou `bash scripts/up.sh` |
| Configuration déclarative | Kustomize (base + overlays dev / light / prod), Helm pour les composants tiers | `deploy/`, `infra/helm/`, `observability/values/` |
| Déploiement continu | GitOps pull : la CI met à jour le tag dans Git, Argo CD synchronise | `deploy/argocd/`, `docs/gitops.md` |
| Auto-réparation | liveness probe (redémarrage), readiness (retrait du trafic), ReplicaSet (recréation) | sondes dans `deploy/base/*/deployment.yaml` |
| Continuité pendant les opérations | `PodDisruptionBudget` | `deploy/base/*/pdb.yaml` |
| Changement de broker sans code | composant Dapr remplacé (RabbitMQ ↔ Redis ↔ AWS SQS) | `bash scripts/switch-broker.sh redis --k8s` (`--gitops` si Argo CD est actif) |
| Accès aux consoles | port-forwards regroupés | `bash scripts/ui.sh` |
| Contrôle de bon fonctionnement | scénario de bout en bout en 11 étapes | `MODE=k8s bash tests/e2e/scenario.sh` |

## 3. Supervision

**Le monitoring collecte et affiche ; la supervision décide et agit** (voir
`docs/supervision.md`).

| Tâche | Comment | Fichiers / commande |
|---|---|---|
| Collecte des métriques | Prometheus : services, sidecars Envoy et Dapr, CNPG, Kafka, RabbitMQ, Redis | `observability/monitors/` |
| Supervision technique (exploitants) | dashboard « Supervision technique » : CPU, mémoire, redémarrages, HPA, lag Kafka, files RabbitMQ | `observability/dashboards/technique.json` |
| Ressenti utilisateur (métier) | dashboard « Ressenti utilisateur » : Apdex, p95, taux d'erreurs, disponibilité | `observability/dashboards/ressenti-utilisateur.json` |
| Indicateurs métier | CA gagné, pipeline, opportunités gagnées | `observability/dashboards/metier.json` |
| Alerte et notification | règles Prometheus → Alertmanager → e-mail (Mailpit) | `observability/rules/crm-rules.yaml` ; `bash scripts/demo-alert.sh` |
| Actions automatiques | HPA / KEDA (charge), liveness (blocage), Argo CD (dérive) | `deploy/autoscaling/` |
| Diagnostic | logs JSON corrélés par `trace_id` (Loki), traces (Tempo), graphe du mesh (Kiali) | `docs/supervision.md` |

## 4. Planification

Anticiper les besoins en capacité à partir de mesures.

| Tâche | Comment | Fichiers / commande |
|---|---|---|
| Dimensionnement des pods | `requests` calées sur la consommation au repos, `limits` sur le pic mesuré | `deploy/base/*/deployment.yaml`, `deploy/overlays/light/` |
| Élasticité | HPA (CPU) et KEDA (lag Kafka, profondeur des files) avec bornes min / max | `deploy/autoscaling/`, ADR 0010 |
| Mesure de la capacité | tests k6 : 62 req/s à 0 % d'erreur sur le profil léger ; saturation mesurée au-delà | `bash scripts/load-test.sh`, `docs/autoscaling.md` §3 |
| Profils d'environnement | light (VM de 16 Go), dev, prod (3 réplicas, PDB, anti-affinité) | `deploy/overlays/` |
| Prévision | alertes de tendance (`predict_linear`) sur le disque et le lag (Monitoring 2.0) | `observability/rules/crm-rules.yaml` |
| Limites de la plateforme | le profil complet demande ~24 Go pour Docker ; constat documenté | `README.md` (prérequis) |

## 5. Sécurité

| Tâche | Comment | Fichiers / commande |
|---|---|---|
| Chiffrement des échanges | mTLS STRICT Istio entre tous les pods ; mTLS Dapr pour les appels entre sidecars (port 50002) | `deploy/istio/mtls.yaml`, `dapr/kubernetes/config.yaml`, ADR 0002 |
| Authentification | JWT RS256 émis par auth-service, validé par Istio (`RequestAuthentication`) et par chaque service | `deploy/istio/request-authentication.yaml`, ADR 0011 |
| Autorisation | `AuthorizationPolicy` par service ; rôles applicatifs (admin, manager, commercial) ; liste d'accès Dapr | `deploy/istio/authorization-policies.yaml` |
| Segmentation réseau | NetworkPolicy « deny all » + ouvertures explicites dans `crm` et `crm-data` | `deploy/security/network-policies.yaml` |
| Gestion des secrets | Sealed Secrets : seule la version chiffrée est dans Git | `scripts/seal-secrets.sh`, `deploy/secrets/`, ADR 0008 |
| Chaîne logicielle (DevSecOps) | hadolint, Checkstyle, SpotBugs, bandit, Trivy (images + manifests), images non-root | `.github/workflows/` |
| Conformité RGPD | droit à l'oubli propagé par événement, masquage des données personnelles dans les logs, journal d'audit | `docs/securite-rgpd.md`, `bash tests/e2e/gdpr.sh` |

## Lien avec le cours

- **Administration selon OSI** : les cinq activités (maintenance, exploitation, supervision,
  planification, sécurité) structurent ce document ; chaque tâche y est rattachée à un
  outil et à une commande vérifiable.
- **Monitoring vs supervision** : la supervision ajoute la décision et l'action (alertes,
  HPA, liveness, self-heal) à la simple collecte.
- **DevOps / GitOps** : exploitation et maintenance reposent sur Git et sur la
  réconciliation automatique plutôt que sur des interventions manuelles.
- **Sécurité, conformité** : mTLS, RBAC, segmentation, secrets chiffrés, RGPD, ISO 27001.
