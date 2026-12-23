# Rapport : CRM cloud native en microservices

Projet du module **Administration des réseaux et des services** (ENIT).

## 1. Résumé

Un CRM (clients, contacts, pipeline commercial, activités, notifications, tableau de bord)
découpé en **six microservices** et un frontend, déployé sur **Kubernetes** (kind), avec :

- **Dapr** pour le développement : Pub/Sub, state store, invocation de services, secrets ;
- **Istio** pour la connectivité et la sécurité : mTLS, JWT, autorisations, routage fin ;
- **Kafka** (événements métier) et **RabbitMQ** (commandes de notification), interchangeable
  avec Redis Streams ou AWS SQS sans toucher au code ;
- **une base PostgreSQL par service** (opérateur CloudNativePG) et **Redis** ;
- **HPA + KEDA**, mesurés par des tests de charge k6 ;
- **Prometheus, Grafana (4 dashboards), Alertmanager, Loki, Tempo, Kiali** ;
- **CI GitHub Actions + GitOps Argo CD**, NetworkPolicies, Sealed Secrets, Trivy ;
- **RGPD** : droit à l'oubli de bout en bout, masquage des logs, journal d'audit.

Tout se lance avec `make up` (ou `bash scripts/up.sh` sans GNU Make). Deux scénarios
automatisés valident le résultat : `tests/e2e/scenario.sh` (parcours métier en 11 étapes) et
`tests/e2e/gdpr.sh` (effacement RGPD).

Documents détaillés : [architecture](architecture.md), [événements](evenements.md),
[déploiement](deploiement.md), [Dapr](dapr.md), [supervision](supervision.md),
[autoscaling](autoscaling.md), [GitOps](gitops.md), [sécurité et RGPD](securite-rgpd.md),
[administration OSI](administration-osi.md), [ADR](adr/README.md),
[script de soutenance](demo-soutenance.md).

## 2. Notion du cours → fichiers du projet → démo

| # | Notion du cours | Où elle est implémentée | Démo / preuve |
|---|---|---|---|
| 1 | **Microservices** : couplage faible, responsabilité unique, API dédiée | `services/*` : 6 services, chacun avec sa base, son API REST versionnée `/api/v1` (OpenAPI) ; communication par événements (`docs/evenements.md`) ; outbox transactionnelle (ADR 0007) | `tests/e2e/scenario.sh` ; Swagger de chaque service |
| 1 | **DevOps** : CI (lint, build, tests), CD, IaC | `.github/workflows/` (workflow réutilisable `_service.yml`) ; `deploy/` (Kustomize), `infra/` (kind, Helm), `Makefile` | onglet Actions GitHub ; `make up` |
| 2 | **Docker** : multi-stage, non-root, volumes, réseaux, Compose, health checks | `services/*/Dockerfile` (multi-stage, `USER` non-root, `HEALTHCHECK`) ; `docker-compose.yml` (volumes nommés, réseau dédié, sidecars Dapr) | `make compose-up` puis `docker compose ps` (tous `healthy`) |
| 3 | **Kubernetes** : Pod, Deployment, ReplicaSet | `deploy/base/*/deployment.yaml` | `kubectl get deploy,rs,pods -n crm` |
| 3 | Services ClusterIP / NodePort / LoadBalancer | ClusterIP pour chaque service ; NodePort 30080 de l'Istio Ingress Gateway publié par kind sur `localhost:9080` (`infra/kind/`) ; en cloud, le même Service passerait en `LoadBalancer` (non réalisé : pas de cloud) | `kubectl get svc -A` |
| 3 | PV / PVC | volumes des bases CNPG, de Kafka (Strimzi), de RabbitMQ, de Prometheus et Loki | `kubectl get pvc -A` |
| 3 | ConfigMaps, Secrets | `deploy/base/*/configmap.yaml` ; Secrets produits par Sealed Secrets (`deploy/secrets/`) | `kubectl get cm,secret -n crm` |
| 3 | Rolling update, rollback | stratégie `maxSurge: 1` / `maxUnavailable: 0` | `bash scripts/demo-rolling-update.sh` (0 erreur), `kubectl rollout undo` |
| 3 | HPA, limites CPU / mémoire | `deploy/autoscaling/`, `resources` de chaque conteneur | `bash scripts/load-test.sh` |
| 4 | **Dapr** : sidecar, Pub/Sub, state store, invocation, secrets | `dapr/kubernetes/` (composants, configuration, résilience) ; annotations `dapr.io/*` ; appels `localhost:3500` dans le code | `dapr list -k` ; dashboard Dapr |
| 4 | **Abstraction du broker** | `crm-notifications` = RabbitMQ, Redis ou AWS SQS : un seul fichier YAML change | `bash scripts/switch-broker.sh redis --k8s` puis le scénario e2e |
| 5 | **Istio** : routage, load balancing | `deploy/istio/virtualservices.yaml`, `destinationrules.yaml`, `gateway.yaml` | Kiali, graphe du namespace `crm` |
| 5 | mTLS, RBAC | `mtls.yaml` (STRICT), `request-authentication.yaml` (JWT), `authorization-policies.yaml` | Kiali : cadenas ; `istio_requests_total{connection_security_policy="mutual_tls"}` |
| 5 | Observabilité du mesh | `telemetry.yaml` (traces vers Tempo, journaux d'accès), métriques Envoy | dashboard « Service mesh » |
| 5 | **Dapr + Istio ensemble** | Dapr pour l'applicatif, Istio pour le réseau ; port 50002 de Dapr exclu d'Envoy et protégé par le mTLS Dapr (ADR 0002) | trace Tempo : passerelle → sales → Kafka → consommateurs |
| 6 | **Rolling, Canary, Blue-Green, Shadowing** | `deploy/istio/demos/` ; tableau risque / complexité / temps d'arrêt dans `docs/deploiement.md` | `demo-canary.sh`, `demo-blue-green.sh`, `demo-shadowing.sh` |
| 7 | **GitOps** : Git source de vérité, pull, self-heal, rollback | `deploy/argocd/` (app of apps, `selfHeal`, `prune`) | `demo-gitops-local.sh` (`change`, `revert`), `demo-selfheal.sh` |
| 8 | **DevSecOps** : Trivy, sécurité dès le début | `.github/workflows/_service.yml` (hadolint, SpotBugs, bandit, Trivy SARIF), `manifests.yml` (kubeconform, Trivy config) ; `deploy/security/` | onglet Security de GitHub ; `kubectl get networkpolicy -A` |
| 9 | **Monitoring vs supervision** ; Monitoring 1.0 / 2.0 | `observability/rules/crm-rules.yaml` : seuils fixes (1.0) et `predict_linear` (2.0) ; actions automatiques : HPA, liveness, self-heal | `bash scripts/demo-alert.sh` (e-mail dans Mailpit) |
| 10 | **Supervision technique / ressenti utilisateur** | dashboards `technique.json` et `ressenti-utilisateur.json` (Apdex, p95, erreurs) ; `metier.json` | Grafana, dossier « CRM » |
| 11 | **Trois piliers** : logs, métriques, traces | Loki (logs JSON + `trace_id`), Prometheus, Tempo ; corrélation par `traceparent`, y compris à travers l'outbox (ADR 0012) | Grafana Explore : d'un log à sa trace |
| 12 | **Administration OSI** | `docs/administration-osi.md` | section 3 ci-dessous |
| 13 | **RGPD**, ISO 27001 | `DELETE /api/v1/customers/{id}/gdpr` propagé par `crm.customer.deleted` ; masquage e-mail / téléphone / IP dans les logs ; table `audit_log` (ADR 0013) | `bash tests/e2e/gdpr.sh` |

## 3. Les cinq activités d'administration (OSI)

Détail dans [administration-osi.md](administration-osi.md).

| Activité | Dans le projet |
|---|---|
| **Maintenance** | rolling update sans interruption, canary, blue-green, `git revert`, migrations Flyway / Alembic, opérateurs de données |
| **Exploitation** | `make up`, Kustomize + Helm, Argo CD, sondes et PDB, bascule de broker, scénario e2e |
| **Supervision** | Prometheus, 4 dashboards, alertes e-mail, Loki, Tempo, Kiali, actions automatiques |
| **Planification** | requests / limits mesurées, HPA + KEDA, tests k6, alertes de tendance |
| **Sécurité** | mTLS, JWT, AuthorizationPolicy, NetworkPolicy, Sealed Secrets, Trivy, RGPD |

## 4. Résultats mesurés

| Vérification | Résultat |
|---|---|
| Scénario e2e (Compose et Kubernetes) | 11 étapes réussies : connexion → client → opportunité gagnée → e-mail → KPI → tâche → notification → Kafka → RabbitMQ |
| Effacement RGPD | 12 vérifications réussies, dont l'absence de l'e-mail en clair dans les logs |
| Tests | Java : JUnit + Testcontainers, couverture ≥ 70 % (JaCoCo) ; Python : pytest, 15 + 12 + 11 tests ; frontend : Vitest |
| Rolling update | 63 requêtes pendant la mise à jour, 0 erreur |
| Canary | 88 / 12 puis 42 / 58 mesurés pour des poids 90 / 10 et 50 / 50 |
| Injection de pannes | abort 30 % : 16 réponses 503 sur 50 |
| Charge (profil léger, 20 + 5 VU) | 62 req/s, 0 % d'erreurs, p95 lecture 535 ms ; scale-out 1 → 2 puis scale-in |
| Alerte | `CRMDatabaseDown` déclenchée puis e-mail reçu dans Mailpit |
| GitOps | 7 Applications `Synced` / `Healthy` ; déploiement et rollback par Git en ~2 min ; dérive corrigée en 2 s |
| Segmentation | accès à PostgreSQL, RabbitMQ et aux services du CRM depuis un autre namespace : bloqué |

Le test de charge a d'abord échoué et a révélé cinq défauts réels, corrigés depuis (sonde
liveness bloquée, code synchrone dans des gestionnaires `async`, liste d'activités non
paginée, recalcul concurrent du cache, limite CPU trop basse) : voir
`docs/autoscaling.md` §3.

## 5. Captures d'écran à prendre

| # | Écran | Ce qu'il montre |
|---|---|---|
| 1 | Frontend : tableau de bord après le scénario | CA gagné, pipeline par étape |
| 2 | Terminal : `tests/e2e/scenario.sh` | les 11 étapes vertes |
| 3 | Mailpit | e-mail « opportunité gagnée » et e-mail d'alerte |
| 4 | Kiali, graphe du namespace `crm` | services, cadenas mTLS, trafic |
| 5 | Kiali pendant le canary | répartition v1 / v2 |
| 6 | Grafana « Ressenti utilisateur » | Apdex, p95, taux d'erreurs (et pendant l'injection de pannes) |
| 7 | Grafana « Supervision technique » pendant k6 | montée puis descente des réplicas |
| 8 | Grafana « Métier » | CA gagné, opportunités |
| 9 | Grafana « Service mesh » | trafic entre services |
| 10 | Tempo : une trace complète | passerelle → sales-service → Kafka → 3 consommateurs |
| 11 | Loki : logs filtrés par `trace_id` | logs JSON avec données masquées |
| 12 | Alertmanager | alerte `CRMDatabaseDown` active |
| 13 | Argo CD : arbre des Applications | app of apps, toutes `Synced` / `Healthy` |
| 14 | Argo CD pendant le self-heal | dérive détectée puis corrigée |
| 15 | Terminal : `kubectl get hpa -n crm -w` + résumé k6 | scale-out, seuils verts |
| 16 | RabbitMQ : files de notification-service | messages consommés |
| 17 | Dapr dashboard | applications, composants, sidecars |
| 18 | GitHub Actions + onglet Security | pipeline vert, résultats Trivy |
| 19 | Terminal : `tests/e2e/gdpr.sh` | effacement propagé, audit |

## 6. Limites et améliorations possibles

| Limite | Conséquence | Amélioration |
|---|---|---|
| Mémoire : la pile complète demande ~24 Go pour Docker | sur une VM de 16 Go, profil léger plafonné à 2 réplicas ; à 3 réplicas le plan de contrôle kind tombait | `.wslconfig` (`memory=24GB`) ou cluster managé (EKS, AKS, GKE), à décrire en Terraform (`infra/terraform/` reste vide) |
| Profil complet k6 (40 + 10 VU) sur le profil léger | 0,18 % d'erreurs, p95 1,9 s : saturation à 2 réplicas | profil `dev` (max 8) sur une machine plus grande ; workers uvicorn multiples |
| Cluster kind mono-machine | pas de vraie haute disponibilité (nœuds dans la même VM) | cluster multi-zones, anti-affinité réelle |
| RGPD : notifications in-app (Redis) non purgées lors d'un effacement | données résiduelles jusqu'à expiration | consommer `crm.customer.deleted` dans notification-service |
| Rétention Loki de 72 h | historique de logs court | stockage objet (S3 / MinIO) et rétention par flux |
| Chart Helm Tempo marqué « déprécié » | migration à prévoir | chart `tempo-distributed` ou Tempo via l'opérateur |
| Dépôt GitHub : `repoURL` à renseigner (`CHANGE-ME`) | Argo CD suit un dépôt Git local pour la démo | pousser sur GitHub et remplacer `CHANGE-ME` |
| Alertes : e-mail vers Mailpit uniquement | pas d'astreinte réelle | Slack / PagerDuty, routage par sévérité |
| Monitoring 2.0 limité à `predict_linear` | pas de détection d'anomalies | modèles saisonniers, SLO avec budget d'erreur (Sloth, Pyrra) |
| Secrets : clé Sealed Secrets propre au cluster | recréer le cluster impose de rechiffrer | sauvegarde de la clé, ou External Secrets + Vault |

## Lien avec le cours

Ce rapport fait le lien entre chaque notion du cours et sa mise en œuvre (section 2), range
les tâches selon les cinq activités d'administration OSI (section 3), et appuie chaque
affirmation sur une mesure ou une démo reproductible (sections 4 et 5). Les limites
(section 6) montrent les compromis faits entre la cible de production et une machine
d'étudiant.
