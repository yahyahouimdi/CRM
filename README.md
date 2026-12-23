# CRM cloud native en microservices

Projet du module **Administration des réseaux et des services** (ENIT).
Un CRM (clients, contacts, pipeline commercial, activités, notifications, tableau de bord)
découpé en microservices et déployé sur **Kubernetes**, avec **Dapr** (Pub/Sub, state store,
invocation de services), **Istio** (mTLS, JWT, routage, canary), **Kafka** et **RabbitMQ**
(communication asynchrone), **Redis**, **une base PostgreSQL par microservice**,
**autoscaling** (HPA + KEDA), **supervision** (Prometheus, Grafana, Loki, Tempo, Kiali) et
**GitOps** (Argo CD).

Rapport : [docs/rapport.md](docs/rapport.md) · script de soutenance :
[docs/demo-soutenance.md](docs/demo-soutenance.md).

## Architecture

```mermaid
flowchart LR
  U[Navigateur] --> GW[Istio Ingress Gateway<br/>localhost:9080]
  subgraph crm [namespace crm : mTLS STRICT, chaque pod = app + daprd + Envoy]
    FE[frontend<br/>React + Nginx]
    AUTH[auth-service<br/>Spring Boot]
    CUS[customer-service<br/>Spring Boot]
    SAL[sales-service<br/>Spring Boot]
    ACT[activity-service<br/>FastAPI]
    NOT[notification-service<br/>FastAPI]
    ANA[analytics-service<br/>FastAPI]
  end
  GW --> FE & AUTH & CUS & SAL & ACT & NOT & ANA
  subgraph data [namespace crm-data]
    K[(Kafka<br/>Strimzi)]
    R[(RabbitMQ)]
    RD[(Redis)]
    PG[(PostgreSQL ×5<br/>CloudNativePG)]
    MP[Mailpit SMTP]
  end
  AUTH & CUS & SAL & ACT -- "Dapr Pub/Sub crm-events" --> K
  K --> SAL & ACT & NOT & ANA
  NOT -- "Dapr Pub/Sub crm-notifications" --> R
  NOT --> MP
  NOT & ANA -- "state store Dapr" --> RD
  AUTH & CUS & SAL & ACT & ANA --> PG
  OBS[Prometheus · Grafana · Loki · Tempo · Kiali] -.-> crm
  ARGO[Argo CD] -. "GitOps pull" .-> crm
```

| Service | Stack | Base de données | Rôle |
|---|---|---|---|
| auth-service | Spring Boot 4, Java 21 | PostgreSQL `auth_db` | utilisateurs, rôles, JWT RS256, JWKS |
| customer-service | Spring Boot | PostgreSQL `customer_db` | clients, contacts, effacement RGPD, journal d'audit |
| sales-service | Spring Boot | PostgreSQL `sales_db` | leads, opportunités, pipeline |
| activity-service | Python 3.12, FastAPI | PostgreSQL `activity_db` | tâches, rendez-vous, notes |
| notification-service | FastAPI | Redis (state store Dapr) | e-mails, notifications in-app |
| analytics-service | FastAPI | PostgreSQL `analytics_db` + cache Redis | KPIs, métriques métier |
| frontend | React 19, Vite, TypeScript, Nginx non-root | – | interface web |

Détails : [architecture](docs/architecture.md) · [événements](docs/evenements.md) ·
[décisions (ADR)](docs/adr/README.md).

## Prérequis

| Outil | Rôle | Vérification |
|---|---|---|
| Docker Desktop, **≥ 16 Go de RAM pour la VM** (24 Go pour le profil complet) | conteneurs, kind | `docker info --format '{{.MemTotal}}'` |
| kubectl | client Kubernetes | `kubectl version --client` |
| kind v0.33 | cluster local | `kind version` |
| Helm v4 | composants tiers | `helm version` |
| istioctl 1.32.2 | installation d'Istio | `istioctl version --remote=false` |
| Dapr CLI 1.19 (optionnel) | `dapr list -k`, dashboard | `dapr version` |
| kubeseal 0.41.2 | chiffrement des secrets | `kubeseal --version` |
| Git Bash (Windows) ou bash | scripts | `bash --version` |
| GNU Make (optionnel) | raccourcis ; sinon `bash scripts/…` | `make --version` |
| Python 3.12, Node 22 (développement) | tests locaux | `python --version`, `node --version` |

Java 21, Maven et k6 ne sont pas nécessaires en local : les builds Java
(`scripts/mvn-docker.sh`) et k6 (`grafana/k6:2.4.0`) tournent dans des conteneurs.
Les versions exactes de tous les composants sont épinglées dans [CLAUDE.md](CLAUDE.md).

## Démarrage en une commande (Kubernetes)

```bash
make up                                  # cluster kind + plateforme + application
# sans GNU Make :
bash scripts/up.sh
# machine avec 16 Go pour Docker :
OVERLAY=light bash scripts/up.sh
```

Puis :

```bash
set -a; source .secrets/k8s.env; set +a  # identifiants générés (jamais commités)
MODE=k8s bash tests/e2e/scenario.sh      # parcours métier complet : 11 étapes
bash scripts/ui.sh                        # consoles d'administration (port-forwards)
```

## Interfaces

| Interface | URL | Identifiants |
|---|---|---|
| **CRM** (via l'Istio Ingress Gateway) | http://localhost:9080 | `manager@crm.local`, `commercial1@crm.local`, `commercial2@crm.local` / `$CRM_DEMO_PASSWORD` ; admin : `$CRM_ADMIN_EMAIL` / `$CRM_ADMIN_PASSWORD` |
| **Grafana** (dossier « CRM » : 4 dashboards) | http://localhost:3001 | `admin` / `$GRAFANA_ADMIN_PASSWORD` |
| Prometheus | http://localhost:9091 | – |
| Alertmanager | http://localhost:9093 | – |
| **Kiali** (graphe du service mesh) | http://localhost:20001 | – |
| **Tempo** (traces, via Grafana → Explore) | http://localhost:3001/explore | – |
| **Argo CD** | https://localhost:8443 | `admin` / `kubectl -n argocd get secret argocd-initial-admin-secret -o jsonpath='{.data.password}' \| base64 -d` |
| **RabbitMQ** | http://localhost:15672 | `$RABBITMQ_USER` / `$RABBITMQ_PASSWORD` |
| **Mailpit** (remplace MailHog, abandonné) | http://localhost:8025 | – |
| **Dapr dashboard** | http://localhost:8088 | – |

Les variables `$…` viennent de `.secrets/k8s.env`, généré par `scripts/seal-secrets.sh`.
Tous les ports sauf 9080 sont ouverts par `bash scripts/ui.sh`.

## Démonstrations

| Thème | Commande | Document |
|---|---|---|
| Parcours métier | `MODE=k8s bash tests/e2e/scenario.sh` | [architecture](docs/architecture.md) |
| Rolling update / rollback | `bash scripts/demo-rolling-update.sh` | [déploiement](docs/deploiement.md) |
| Changer de broker sans code (Dapr) | `bash scripts/switch-broker.sh redis --k8s` | [Dapr](docs/dapr.md) |
| Canary, blue-green, shadowing, pannes (Istio) | `bash scripts/demo-canary.sh`, `demo-blue-green.sh`, `demo-shadowing.sh`, `demo-fault-injection.sh abort` | [déploiement](docs/deploiement.md) |
| Alerte et e-mail | `bash scripts/demo-alert.sh` | [supervision](docs/supervision.md) |
| Autoscaling sous charge | `READ_VUS=20 WRITE_VUS=5 SCALE=0.5 bash scripts/load-test.sh` | [autoscaling](docs/autoscaling.md) |
| GitOps, self-heal, rollback par Git | `OVERLAY=light bash scripts/demo-gitops-local.sh` puis `demo-selfheal.sh`, `… change`, `… revert` | [GitOps](docs/gitops.md) |
| Droit à l'oubli (RGPD) | `MODE=k8s bash tests/e2e/gdpr.sh` | [sécurité et RGPD](docs/securite-rgpd.md) |

`make help` liste les mêmes actions sous forme de cibles (`make demo-canary`,
`make load-test`, …).

## Développement local (Docker Compose)

```bash
cp .env.example .env            # puis remplacer les mots de passe « change-me-… »
docker compose up -d --build    # ou : make compose-up
bash tests/e2e/scenario.sh      # même scénario, sur http://localhost:3000
```

Consoles locales : CRM http://localhost:3000 · Mailpit :8025 · RabbitMQ :15672 · Kafka UI
:8090 · Swagger : ports 18081 à 18086 (`/swagger-ui.html` pour Java, `/docs` pour Python).

## Tests

```bash
make test                                         # tous les services
bash scripts/mvn-docker.sh sales-service verify   # Java : JUnit + Testcontainers + JaCoCo ≥ 70 %
bash scripts/mvn-docker.sh sales-service -Plint verify   # + Checkstyle + SpotBugs (comme la CI)
cd services/activity-service && .venv/Scripts/python -m pytest   # Python (bin/ sous Linux)
cd services/frontend && npm test                  # Vitest
```

## Arborescence

```
services/        6 microservices + frontend (Dockerfiles multi-stage, non-root)
dapr/            composants Dapr (Compose et Kubernetes), résilience, brokers interchangeables
deploy/          Kustomize : base, overlays (dev, light, prod), data, istio, autoscaling,
                 security (NetworkPolicy), secrets (SealedSecret), argocd
observability/   valeurs Helm, ServiceMonitors, règles d'alerte, dashboards Grafana
infra/           kind, valeurs Helm de la plateforme
scripts/         installation, démos, tests de charge
tests/           e2e (bash), load (k6)
docs/            rapport, architecture, déploiement, supervision, GitOps, RGPD, OSI, ADR
.github/         CI GitHub Actions (build, tests, qualité, Trivy, GitOps)
```

## Documentation

| Document | Contenu |
|---|---|
| [rapport.md](docs/rapport.md) | Notion du cours → fichiers → démo, résultats mesurés, captures, limites |
| [demo-soutenance.md](docs/demo-soutenance.md) | Déroulé de 10 à 15 minutes avec les commandes exactes |
| [architecture.md](docs/architecture.md) | Schémas C4, flux d'événements, séquence « opportunité gagnée » |
| [evenements.md](docs/evenements.md) | Catalogue des événements (CloudEvents + schémas JSON) |
| [deploiement.md](docs/deploiement.md) | Kubernetes, opérateurs, stratégies de déploiement comparées |
| [dapr.md](docs/dapr.md) | Composants, abstraction du broker, Dapr + Istio |
| [supervision.md](docs/supervision.md) | Métriques, dashboards, alertes, logs, traces, Monitoring 1.0 / 2.0 |
| [autoscaling.md](docs/autoscaling.md) | HPA, KEDA, tests k6 et résultats |
| [gitops.md](docs/gitops.md) | CI, Argo CD, Sealed Secrets, push vs pull |
| [securite-rgpd.md](docs/securite-rgpd.md) | mTLS, JWT, NetworkPolicy, RGPD, ISO 27001 |
| [administration-osi.md](docs/administration-osi.md) | Les 5 activités d'administration appliquées au projet |
| [adr/](docs/adr/README.md) | 13 décisions d'architecture |

## Limites connues

- La pile complète demande ~24 Go de RAM pour Docker. Avec 16 Go, utiliser
  `OVERLAY=light`, plafonné à 2 réplicas par service.
- Argo CD suit un dépôt Git local par défaut : pour GitHub, remplacer `CHANGE-ME` dans
  `deploy/argocd/` (voir [gitops.md](docs/gitops.md)).
- Autres limites et améliorations : [rapport.md §6](docs/rapport.md#6-limites-et-améliorations-possibles).
