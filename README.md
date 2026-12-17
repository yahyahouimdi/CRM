# CRM cloud native en microservices

Projet du module **Administration des réseaux et des services** (ENIT).
Un CRM (clients, contacts, pipeline commercial, activités, notifications, tableau de bord)
découpé en microservices et déployé sur **Kubernetes**, avec **Dapr** (Pub/Sub, state store,
invocation de services), **Istio** (mTLS, routage, canary), **Kafka** et **RabbitMQ**
(communication asynchrone), **Redis**, **une base PostgreSQL par microservice**,
**autoscaling** (HPA + KEDA) et **supervision** (Prometheus, Grafana, Loki, Tempo, Kiali).

> État : **phase 0** (cadrage et squelette). Le code des services arrive en phase 1.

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

## Démarrage rapide

```bash
cp .env.example .env          # puis changer les mots de passe
make help                     # toutes les cibles
make compose-up               # phase 1 : tout en local avec Docker Compose
make up                       # phases 2+ : cluster kind + plateforme + application
```

## Documentation

| Document | Contenu |
|---|---|
| [architecture.md](docs/architecture.md) | Schémas C4, flux d'événements, séquence « opportunité gagnée » |
| [evenements.md](docs/evenements.md) | Catalogue des événements (CloudEvents + schémas JSON) |
| [adr/](docs/adr/README.md) | Décisions d'architecture |
| deploiement.md, supervision.md, gitops.md, securite-rgpd.md, administration-osi.md, rapport.md | Rédigés au fil des phases 2 à 8 |
