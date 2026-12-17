# CRM cloud native en microservices

Projet du module **Administration des réseaux et des services** (ENIT).
Un CRM (clients, contacts, pipeline commercial, activités, notifications, tableau de bord)
découpé en microservices et déployé sur **Kubernetes**, avec **Dapr** (Pub/Sub, state store,
invocation de services), **Istio** (mTLS, routage, canary), **Kafka** et **RabbitMQ**
(communication asynchrone), **Redis**, **une base PostgreSQL par microservice**,
**autoscaling** (HPA + KEDA) et **supervision** (Prometheus, Grafana, Loki, Tempo, Kiali).

> État : **phase 1** : les 6 microservices et le frontend tournent en local avec Docker Compose
> (sidecars Dapr, Kafka, RabbitMQ, Redis, une base PostgreSQL par service). Kubernetes : phase 2.

## Architecture en bref

```mermaid
flowchart LR
  U[Navigateur] --> GW[Istio Ingress Gateway]
  GW --> FE[frontend<br/>React + Nginx]
  GW --> AUTH[auth-service<br/>Spring Boot]
  GW --> CUS[customer-service<br/>Spring Boot]
  GW --> SAL[sales-service<br/>Spring Boot]
  GW --> ACT[activity-service<br/>FastAPI]
  GW --> NOT[notification-service<br/>FastAPI]
  GW --> ANA[analytics-service<br/>FastAPI]
  CUS & SAL & ACT & AUTH -- "Dapr Pub/Sub<br/>crm-events" --> K[(Kafka)]
  K --> SAL & ACT & NOT & ANA
  NOT -- "Dapr Pub/Sub<br/>crm-notifications" --> R[(RabbitMQ)]
  NOT --> MH[MailHog SMTP]
  NOT & ANA --> RD[(Redis)]
```

Détails : [docs/architecture.md](docs/architecture.md) · événements :
[docs/evenements.md](docs/evenements.md) · décisions : [docs/adr/](docs/adr/README.md).

| Service | Stack | Base de données |
|---|---|---|
| auth-service | Spring Boot, Java 21 | PostgreSQL `auth_db` |
| customer-service | Spring Boot | PostgreSQL `customer_db` |
| sales-service | Spring Boot | PostgreSQL `sales_db` |
| activity-service | Python, FastAPI | PostgreSQL `activity_db` |
| notification-service | Python, FastAPI | Redis (state store Dapr) |
| analytics-service | Python, FastAPI | PostgreSQL `analytics_db` + cache Redis |
| frontend | React, Vite, TypeScript, Nginx | – |

## Prérequis

| Outil | Rôle | Vérification |
|---|---|---|
| Docker Desktop (≥ 16 Go de RAM conseillés) | conteneurs, kind | `docker info` |
| kubectl | client Kubernetes | `kubectl version --client` |
| kind | cluster local | `kind version` |
| Helm 3 | installation des composants tiers | `helm version` |
| istioctl | installation d'Istio | `istioctl version --remote=false` |
| Dapr CLI | dashboard, outils Dapr | `dapr version` |
| Java 21 + Maven Wrapper | services Spring Boot | `java -version` |
| Python 3.12 | services FastAPI | `python --version` |
| Node 20+ | frontend | `node --version` |
| GNU Make | cibles du projet | `make --version` |
| k6 | tests de charge | `k6 version` |
| Trivy, hadolint (optionnel en local) | DevSecOps | `trivy --version`, `hadolint --version` |

## Démarrage rapide (local, Docker Compose)

Seul Docker est indispensable : les services Java sont compilés dans des conteneurs JDK 21.

```bash
cp .env.example .env            # puis remplacer les mots de passe « change-me-… »
docker compose up -d --build    # ou : make compose-up  (premier build : ~10 min)
docker compose ps               # tous les conteneurs doivent être « healthy » / « running »
bash tests/e2e/scenario.sh      # parcours complet automatisé (voir ci-dessous)
```

| Interface | URL | Identifiants |
|---|---|---|
| CRM (frontend) | http://localhost:3000 | `admin@crm.local` / `CRM_ADMIN_PASSWORD` ; `manager@crm.local`, `commercial1@crm.local`, `commercial2@crm.local` / `CRM_DEMO_PASSWORD` |
| Mailpit (e-mails capturés) | http://localhost:8025 | – |
| RabbitMQ (console de management) | http://localhost:15672 | `RABBITMQ_USER` / `RABBITMQ_PASSWORD` |
| Kafka UI (topics, messages, consumer groups) | http://localhost:8090 | – |
| OpenAPI (Swagger) | auth 18081, customer 18082, sales 18083 : `/swagger-ui.html` ; activity 18084, notification 18085, analytics 18086 : `/docs` | JWT via `POST /api/v1/auth/login` |

Le scénario `tests/e2e/scenario.sh` vérifie : connexion (JWT) → création d'un client →
opportunité NEW → QUALIFIED → PROPOSAL → WON → e-mail dans Mailpit → KPI mis à jour →
tâche de kick-off créée → notification in-app → message présent dans Kafka et dans RabbitMQ.

Changer le broker des notifications **sans toucher au code** (abstraction Dapr) :

```bash
NOTIFICATIONS_BROKER=redis docker compose up -d notification-service-dapr   # RabbitMQ -> Redis Streams
NOTIFICATIONS_BROKER=rabbitmq docker compose up -d notification-service-dapr
```

### Tests

```bash
make test                                   # tout (Java dans Docker, Python, frontend)
bash scripts/mvn-docker.sh sales-service verify     # un service Java (JUnit + Testcontainers + JaCoCo ≥ 70 %)
cd services/activity-service && .venv/Scripts/python -m pytest   # un service Python (pytest + Testcontainers)
cd services/frontend && npm test            # frontend (Vitest)
```

## Démarrage sur Kubernetes (phases 2+)

```bash
make up                         # cluster kind + plateforme + application
```
## Documentation

| Document | Contenu |
|---|---|
| [architecture.md](docs/architecture.md) | Schémas C4, flux d'événements, séquence « opportunité gagnée » |
| [evenements.md](docs/evenements.md) | Catalogue des événements (CloudEvents + schémas JSON) |
| [adr/](docs/adr/README.md) | Décisions d'architecture |
| deploiement.md, supervision.md, gitops.md, securite-rgpd.md, administration-osi.md, rapport.md | Rédigés au fil des phases 2 à 8 |
