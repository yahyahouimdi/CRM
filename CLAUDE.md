# CLAUDE.md : règles du projet « CRM cloud native »

Projet universitaire ENIT, module « Administration des réseaux et des services ».
Sujet : déploiement d'un CRM cloud native en microservices sur Kubernetes, avec Dapr,
Istio, Kafka, RabbitMQ, Redis, PostgreSQL (une base par service), autoscaling et
supervision (Prometheus/Grafana).
Le cahier des charges complet est dans `../PROMPT_CRM_CLOUD_NATIVE.md`. Ce fichier en est
le résumé opérationnel.

## Langue

- Documentation, README, commentaires importants, messages de commit : **français**.
- Identifiants (variables, classes, endpoints, topics, fichiers techniques) : **anglais**.

## Méthode de travail

1. Travailler **phase par phase** (0 à 8, voir plus bas). En fin de phase : lancer les
   vérifications et corriger jusqu'à ce qu'elles passent, faire un commit Conventional
   Commits en français (`feat(sales): ...`, `docs: ...`), afficher un récapitulatif
   (fait / comment vérifier / reste à faire), puis **s'arrêter et attendre « continue »**.
2. Avant tout code dépendant d'une version : vérifier la dernière version stable et
   **épingler la version exacte**. Jamais de tag `latest`. Les versions retenues sont
   listées dans la section « Versions épinglées ».
3. **Aucun secret en clair** dans le dépôt : `.env.example` contient des valeurs d'exemple,
   les Secrets Kubernetes sont chiffrés (Sealed Secrets).
4. Pas d'image Bitnami. Uniquement des images publiques maintenues (images officielles,
   images des opérateurs).
5. Choix discutable → ADR court dans `docs/adr/` (contexte, décision, alternatives,
   conséquences, lien avec le cours).
6. Chaque document de `docs/` se termine par une section **« Lien avec le cours »**.

## Phases

| Phase | Contenu | État |
|---|---|---|
| 0 | Cadrage, squelette, architecture, événements, ADR | terminé |
| 1 | 6 services + frontend en local (Docker Compose + sidecars Dapr), tests | terminé |
| 2 | Kubernetes de base (kind, opérateurs de données, Kustomize) | à faire |
| 3 | Dapr sur Kubernetes, résilience, bascule de broker | à faire |
| 4 | Istio : mTLS, JWT, AuthorizationPolicy, canary, blue-green, shadowing | à faire |
| 5 | Observabilité : Prometheus, Grafana (4 dashboards), Loki, Tempo, Kiali, alertes | à faire |
| 6 | Autoscaling : HPA + KEDA, tests k6 | à faire |
| 7 | CI/CD GitHub Actions, GitOps Argo CD, DevSecOps (Trivy, Sealed Secrets, NetworkPolicy) | à faire |
| 8 | RGPD, documentation finale, script de soutenance | à faire |

## Architecture (résumé)

| Service | Stack | Port conteneur | BDD | Publie | Consomme |
|---|---|---|---|---|---|
| `auth-service` | Spring Boot 4 / Java 21 | 8080 | PostgreSQL `auth_db` | `user.created` | – |
| `customer-service` | Spring Boot | 8080 | PostgreSQL `customer_db` | `customer.created/updated/deleted` | – |
| `sales-service` | Spring Boot | 8080 | PostgreSQL `sales_db` | `lead.created`, `opportunity.stage-changed/won/lost` | `customer.deleted` |
| `activity-service` | FastAPI / Python 3.12 | 8080 | PostgreSQL `activity_db` | `task.due` | `opportunity.won`, `customer.deleted` |
| `notification-service` | FastAPI | 8080 | Redis (state store Dapr) | commandes `notifications.*` | `user.created`, `opportunity.won`, `task.due`, `notifications.*` |
| `analytics-service` | FastAPI | 8080 | PostgreSQL `analytics_db` + cache Redis | – | tous les événements métier |
| `frontend` | React + Vite + TS, Nginx non-root | 8080 | – | – | – |

- Le `app-id` Dapr de chaque service est égal au nom du service.
- Deux composants Pub/Sub Dapr aux **noms logiques** (le code ne connaît que ces noms) :
  - `crm-events` → Kafka (`dapr/components/pubsub-kafka.yaml`) : événements métier, topics
    `crm.<domaine>.<événement>`.
  - `crm-notifications` → RabbitMQ par défaut (`pubsub-rabbitmq.yaml`), interchangeable
    avec `pubsub-redis.yaml` ou `pubsub-aws-sqs.yaml` (même `metadata.name`), via
    `scripts/switch-broker.sh`.
- State store Dapr : `statestore-redis` (idempotence, notifications in-app).
- Catalogue complet des événements : `docs/evenements.md`.

## Conventions de code

- API REST versionnée `/api/v1/...`, documentée en OpenAPI (springdoc / FastAPI natif).
- Santé : Actuator `/actuator/health/liveness` et `/readiness` (Java), `/health/live` et
  `/health/ready` (Python). Métriques Prometheus : `/actuator/prometheus` ou `/metrics`.
- Couches : controller (router) / service / repository, DTO, validation des entrées,
  erreurs au format **RFC 7807 Problem Details**.
- Migrations : Flyway (Java), Alembic (Python). Données de démo (seed) incluses.
- Aucun service n'accède à la base d'un autre. Données d'un autre domaine : Dapr service
  invocation (`http://localhost:3500/v1.0/invoke/<app-id>/method/...`) ou copie locale
  alimentée par événements.
- Publication d'événements : **transactional outbox** (table `outbox` + relais), jamais de
  client Kafka/RabbitMQ dans le code métier : uniquement l'API HTTP Pub/Sub de Dapr.
- Consommateurs **idempotents** : l'`id` CloudEvent est la clé d'idempotence, stockée dans
  Redis via le state store Dapr.
- Logs JSON structurés avec `trace_id`, masquage e-mail / téléphone / IP.
- Tests unitaires ≥ 70 % sur la logique métier ; tests d'intégration Testcontainers.
- Dockerfiles multi-stage, utilisateur non-root, `HEALTHCHECK`.

## Commandes utiles

```bash
make help            # liste des cibles
make compose-up      # environnement local Docker Compose (phase 1)
make test            # tests de tous les services
make up              # cluster kind + plateforme + application (phases 2+)
make down            # supprime le cluster
make demo-canary     # démos de déploiement Istio (phase 4)
make load-test       # test de charge k6 (phase 6)
```

## Versions épinglées

À vérifier et compléter au début de chaque phase concernée (aucune version n'est utilisée
dans le code tant qu'elle n'a pas été vérifiée).

| Composant | Version | Vérifiée le |
|---|---|---|
| Java (images) | `maven:3.9.16-eclipse-temurin-21-alpine` / `eclipse-temurin:21.0.13.1_2-jre-alpine` | 2026-12-17 |
| Spring Boot / springdoc / logstash-encoder / JaCoCo | 4.2.0 / 3.3.0 / 9.0 / 0.8.16 | 2026-12-17 |
| Python (image) | `python:3.12.16-slim` ; FastAPI 0.168.1, SQLAlchemy 2.1.10, Alembic 1.20.1 (cf. requirements.txt) | 2026-12-17 |
| Node / frontend | `node:22.24.0-alpine`, React 19.3.1, Vite 8.4.4, TypeScript 6.0.3 (package.json exact) | 2026-12-17 |
| Nginx | `nginxinc/nginx-unprivileged:1.31.7-alpine` | 2026-12-17 |
| PostgreSQL / Kafka / RabbitMQ / Redis | `postgres:18.7-alpine` / `apache/kafka:4.4.0` (KRaft) / `rabbitmq:4.4.2-management-alpine` / `redis:8.6.10-alpine` | 2026-12-17 |
| Mailpit (remplace MailHog, abandonné depuis 2020) / Kafka UI | `axllent/mailpit:v1.35.1` / `kafbat/kafka-ui:v1.5.1` | 2026-12-17 |
| Dapr | 1.19.3 (`daprio/daprd:1.19.3`, mTLS désactivé via `global.mtls.enabled=false`, ADR 0002) | 2026-12-17 |
| hadolint | `hadolint/hadolint:v2.16.1` | 2026-12-17 |
| Istio | à vérifier (≈ 1.31) | – |
| Strimzi, CloudNativePG, RabbitMQ Operator | à vérifier | – |
| kube-prometheus-stack, Loki, Tempo, Kiali | à vérifier | – |
| KEDA, Argo CD, Sealed Secrets | à vérifier | – |

Notes Spring Boot 4 : starters modulaires (`spring-boot-starter-webmvc`, `-flyway`,
`-security-oauth2-resource-server`, `-restclient`), Jackson 3 (`tools.jackson.*`),
Testcontainers 2 (`org.testcontainers.postgresql.PostgreSQLContainer`).
Sans JDK 21 local : `bash scripts/mvn-docker.sh <service> verify`.

## Arborescence

```
services/        code des 6 microservices + frontend
dapr/components/ composants Dapr (pub/sub, state store, secret store)
deploy/          Kustomize (base, overlays dev/prod/light), istio, data, autoscaling, argocd
observability/   valeurs Helm, ServiceMonitors, PrometheusRules, dashboards JSON
infra/           kind (cluster local), terraform (variante cloud)
scripts/         bootstrap, installation, démos, switch-broker
tests/           e2e (scénarios bash), load (k6)
docs/            architecture, événements, ADR, déploiement, supervision, gitops, RGPD, OSI, rapport
```
