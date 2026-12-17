# Architecture du CRM cloud native

Ce document décrit l'architecture cible : le découpage en microservices, la communication
synchrone et asynchrone, le déploiement sur Kubernetes et la place de Dapr et d'Istio.
Les schémas suivent le modèle **C4** (niveau 1 : contexte, niveau 2 : conteneurs) et sont
écrits en Mermaid pour être versionnés avec le code.

## 1. Le métier

| Domaine | Objets | Service propriétaire |
|---|---|---|
| Identité | utilisateurs, rôles `ADMIN`, `MANAGER`, `COMMERCIAL` | auth-service |
| Clients | entreprises clientes, contacts (personnes rattachées) | customer-service |
| Ventes | leads, opportunités (`NOUVEAU → QUALIFIÉ → PROPOSITION → NÉGOCIATION → GAGNÉ / PERDU`), montant, date prévue | sales-service |
| Activités | tâches, appels, rendez-vous, notes, rappels | activity-service |
| Notifications | e-mails (MailHog en local), notifications in-app | notification-service |
| Pilotage | CA gagné, taux de conversion, opportunités par étape, activité par commercial | analytics-service |

Dans le code, les étapes sont en anglais : `NEW`, `QUALIFIED`, `PROPOSAL`, `NEGOTIATION`,
`WON`, `LOST`.

## 2. Niveau 1 : contexte (C4)

```mermaid
C4Context
  title CRM cloud native : diagramme de contexte
  Person(com, "Commercial", "Gère ses leads, opportunités et activités")
  Person(man, "Manager / Admin", "Pilote l'équipe, consulte le tableau de bord, administre les comptes")
  Person(ops, "Exploitant", "Supervise la plateforme (Grafana, Kiali, Argo CD)")
  System(crm, "CRM cloud native", "Microservices sur Kubernetes")
  System_Ext(smtp, "Serveur SMTP", "MailHog en local, relais SMTP en production")
  System_Ext(git, "GitHub", "Code source, CI (Actions), registre d'images GHCR, source de vérité GitOps")
  Rel(com, crm, "Utilise", "HTTPS")
  Rel(man, crm, "Utilise", "HTTPS")
  Rel(ops, crm, "Supervise", "HTTPS")
  Rel(crm, smtp, "Envoie des e-mails", "SMTP")
  Rel(crm, git, "Argo CD tire la configuration", "HTTPS (pull)")
```

## 3. Niveau 2 : conteneurs (C4)

```mermaid
flowchart TB
  user([Utilisateurs]) -->|HTTPS| igw

  subgraph istio-system
    igw[Istio Ingress Gateway<br/>Gateway + VirtualService<br/>validation JWT]
  end

  subgraph crm["namespace crm (sidecars Envoy + daprd, mTLS STRICT)"]
    fe[frontend<br/>React + Vite, Nginx]
    auth[auth-service<br/>Spring Boot<br/>JWT RS256 + JWKS]
    cus[customer-service<br/>Spring Boot]
    sal[sales-service<br/>Spring Boot]
    act[activity-service<br/>FastAPI]
    notif[notification-service<br/>FastAPI]
    ana[analytics-service<br/>FastAPI]
  end

  subgraph data["namespace crm-data (opérateurs)"]
    pga[(PG auth_db)]
    pgc[(PG customer_db)]
    pgs[(PG sales_db)]
    pgt[(PG activity_db)]
    pgn[(PG analytics_db)]
    kafka[(Kafka KRaft<br/>Strimzi)]
    rabbit[(RabbitMQ<br/>Cluster Operator)]
    redis[(Redis)]
  end

  mail[MailHog / SMTP]

  igw -->|/| fe
  igw -->|/api/v1/auth, /users| auth
  igw -->|/api/v1/customers, /contacts| cus
  igw -->|/api/v1/leads, /opportunities| sal
  igw -->|/api/v1/activities| act
  igw -->|/api/v1/notifications| notif
  igw -->|/api/v1/analytics| ana

  sal -.->|Dapr invocation<br/>vérifie le client| cus

  auth --- pga
  cus --- pgc
  sal --- pgs
  act --- pgt
  ana --- pgn
  ana --- redis
  notif --- redis

  auth & cus & sal & act -->|"publie (crm-events)"| kafka
  kafka -->|"abonnements"| sal & act & notif & ana
  notif <-->|"commandes (crm-notifications)"| rabbit
  notif --> mail
```

Points clés :

- **Une base par service** : chaque service est le seul à accéder à sa base (ADR 0004).
  analytics-service et notification-service n'ont pas accès aux bases des autres : ils
  construisent leur propre vue à partir des événements.
- **Synchrone** : l'entrée passe par l'Istio Ingress Gateway, qui route selon le préfixe
  d'URL. Entre services, les appels passent par **Dapr service invocation** (exemple :
  sales-service vérifie qu'un client existe avant de créer une opportunité et en copie le
  nom).
- **Asynchrone** : uniquement via l'API Pub/Sub de Dapr. Le code ne connaît que des noms
  logiques de composants (`crm-events`, `crm-notifications`), jamais Kafka ou RabbitMQ
  (ADR 0003).
- **Sécurité** : Istio chiffre tout le trafic du namespace `crm` (mTLS STRICT), valide les
  JWT à l'entrée et applique des `AuthorizationPolicy` par service. Chaque service valide
  aussi le JWT (défense en profondeur, et indispensable en Docker Compose sans Istio).

### Table de routage HTTP

| Préfixe | Service | Exemples d'endpoints |
|---|---|---|
| `/` | frontend | application web |
| `/api/v1/auth`, `/api/v1/users` | auth-service | `POST /auth/login`, `GET /users`, `GET /.well-known/jwks.json` |
| `/api/v1/customers`, `/api/v1/contacts` | customer-service | CRUD, recherche paginée, `DELETE /customers/{id}/gdpr` |
| `/api/v1/leads`, `/api/v1/opportunities` | sales-service | `POST /leads/{id}/convert`, `PATCH /opportunities/{id}/stage` |
| `/api/v1/activities` | activity-service | CRUD tâches, appels, rendez-vous, notes |
| `/api/v1/notifications` | notification-service | notifications in-app de l'utilisateur connecté |
| `/api/v1/analytics` | analytics-service | `GET /analytics/dashboard` (KPIs) |

## 4. Anatomie d'un pod applicatif

```mermaid
flowchart LR
  subgraph pod["Pod sales-service (namespace crm)"]
    envoy[istio-proxy<br/>Envoy : mTLS, retries,<br/>métriques, traces]
    app[sales-service<br/>:8080]
    daprd[daprd<br/>:3500 HTTP API]
  end
  in((trafic entrant)) --> envoy --> app
  app -->|"localhost:3500/v1.0/publish"| daprd
  app -->|"localhost:3500/v1.0/invoke"| daprd
  daprd --> envoy --> out((autres services,<br/>Kafka, Redis))
```

Chaque pod du namespace `crm` contient trois conteneurs : l'application, le sidecar
**Envoy** injecté par Istio et le sidecar **daprd** injecté par Dapr. L'application ne parle
qu'à `localhost` ; Dapr lui offre des briques (Pub/Sub, state, invocation, secrets) et Istio
s'occupe du réseau (chiffrement, routage, politiques). Leur cohabitation est décrite dans
l'ADR 0002.

## 5. Flux d'événements

```mermaid
flowchart LR
  subgraph producteurs
    auth[auth-service]
    cus[customer-service]
    sal[sales-service]
    act[activity-service]
  end

  subgraph kafka["crm-events (Kafka)"]
    t1[crm.auth.user-created]
    t2[crm.customer.created<br/>crm.customer.updated]
    t3[crm.customer.deleted]
    t4[crm.sales.lead-created<br/>crm.sales.opportunity-stage-changed<br/>crm.sales.opportunity-lost]
    t5[crm.sales.opportunity-won]
    t6[crm.activity.task-due]
  end

  subgraph rabbit["crm-notifications (RabbitMQ)"]
    q1[notifications.email]
    q2[notifications.inapp]
    dlq[notifications.dlq]
  end

  auth --> t1
  cus --> t2 & t3
  sal --> t4 & t5
  act --> t6

  t3 --> sal & act
  t5 --> act
  t1 & t5 & t6 --> notif[notification-service]
  t1 & t2 & t3 & t4 & t5 & t6 --> ana[analytics-service]

  notif -->|commande| q1 & q2
  q1 & q2 -->|worker| notif
  q1 & q2 -.->|échecs répétés| dlq
```

Deux brokers, deux usages (ADR 0003) :

- **Kafka** porte le **journal des événements métier** : rétention, rejouabilité (on peut
  reconstruire les KPIs d'analytics-service en relisant les topics), plusieurs groupes de
  consommateurs indépendants sur le même topic.
- **RabbitMQ** porte les **files de travail** des notifications : chaque message est une
  commande à exécuter une seule fois (envoyer un e-mail), avec accusé de réception,
  réessais et **dead-letter queue**. La longueur de la file sert aussi de signal
  d'autoscaling (KEDA, phase 6).

notification-service joue deux rôles : il **traduit** les événements métier reçus de Kafka
en commandes de notification qu'il publie dans RabbitMQ, puis, côté **worker**, consomme ces
commandes pour envoyer l'e-mail (SMTP) ou enregistrer la notification in-app (Redis). Cela
découple la réception des événements de l'envoi, plus lent et susceptible d'échouer.

## 6. Séquence : une opportunité passe à GAGNÉ

```mermaid
sequenceDiagram
  autonumber
  actor C as Commercial
  participant FE as frontend
  participant GW as Istio Ingress Gateway
  participant S as sales-service
  participant SDB as sales_db
  participant SD as daprd (sales)
  participant K as Kafka (crm-events)
  participant A as analytics-service
  participant T as activity-service
  participant N as notification-service
  participant R as Redis
  participant Q as RabbitMQ (crm-notifications)
  participant M as MailHog

  C->>FE: Clique « Gagnée »
  FE->>GW: PATCH /api/v1/opportunities/42/stage {"stage":"WON"} + JWT
  GW->>GW: RequestAuthentication (JWT) + AuthorizationPolicy
  GW->>S: requête (mTLS)
  S->>SDB: BEGIN, UPDATE opportunity, INSERT outbox(opportunity.won, opportunity.stage-changed), COMMIT
  S-->>FE: 200 OK (opportunité à jour)
  Note over S,SD: Relais outbox (après commit)
  S->>SD: POST /v1.0/publish/crm-events/crm.sales.opportunity-won (CloudEvent, id = id outbox)
  SD->>K: produit le message
  S->>SDB: UPDATE outbox SET published_at = now()

  par analytics-service
    K->>A: livraison via daprd (abonnement)
    A->>R: idempotence : clé processed:analytics:{id} déjà vue ?
    A->>A: UPDATE KPIs (CA gagné, conversion) dans analytics_db
    A->>R: invalide le cache du dashboard
  and activity-service
    K->>T: livraison via daprd
    T->>T: crée la tâche « Kick-off client » (idempotent)
  and notification-service
    K->>N: livraison via daprd
    N->>R: idempotence
    N->>Q: publie notifications.email + notifications.inapp
    Q->>N: worker consomme notifications.email
    N->>M: e-mail « Opportunité gagnée » (SMTP)
    Q->>N: worker consomme notifications.inapp
    N->>R: enregistre la notification in-app du manager
  end

  FE->>GW: GET /api/v1/analytics/dashboard
  GW->>A: requête
  A-->>FE: KPIs à jour
```

Garanties :

- **Pas d'événement perdu** : l'événement est écrit dans la table `outbox` dans la **même
  transaction** que la modification métier. Si Kafka ou Dapr est indisponible, le relais
  réessaie plus tard (ADR 0007).
- **Pas de double traitement** : la livraison est « au moins une fois ». Chaque consommateur
  vérifie l'`id` du CloudEvent dans Redis avant de traiter (consommateur idempotent).
- **Cohérence à terme** : le tableau de bord est mis à jour quelques millisecondes à quelques
  secondes après la réponse à l'utilisateur.

## 7. Déploiement sur Kubernetes

```mermaid
flowchart TB
  subgraph kind["Cluster kind : 1 control-plane + 2 workers"]
    subgraph ns1[istio-system]
      istiod[istiod]
      igw[ingress gateway]
    end
    subgraph ns2[dapr-system]
      dop[operator, sidecar-injector,<br/>placement, sentry]
    end
    subgraph ns3["crm (istio-injection=enabled)"]
      apps["6 Deployments + frontend<br/>2 réplicas min, HPA, PDB"]
    end
    subgraph ns4["crm-data (hors mesh)"]
      ops["CloudNativePG (5 Cluster)<br/>Strimzi Kafka KRaft<br/>RabbitMQ Cluster<br/>Redis StatefulSet + PVC"]
    end
    subgraph ns5[observability]
      obs["Prometheus, Alertmanager, Grafana<br/>Loki, Tempo, Kiali"]
    end
    subgraph ns6[argocd]
      argo["Argo CD (app of apps)"]
    end
    subgraph ns7[keda]
      keda[KEDA]
    end
  end
  gh[(GitHub : dépôt + GHCR)] -->|pull| argo
  argo -->|sync| ns3 & ns4 & ns5
```

| Namespace | Contenu | Mesh Istio |
|---|---|---|
| `crm` | microservices + frontend | oui (injection activée, mTLS STRICT) |
| `crm-data` | PostgreSQL, Kafka, RabbitMQ, Redis | non (simplicité, opérateurs non compatibles avec tous les sidecars) |
| `observability` | Prometheus, Grafana, Alertmanager, Loki, Tempo, Kiali | non |
| `istio-system`, `dapr-system`, `argocd`, `keda` | plans de contrôle | non |

Le trafic du namespace `crm` vers `crm-data` sort du mesh : il est autorisé par des
`NetworkPolicy` explicites (deny-all par défaut, phase 7).

## 8. Observabilité (aperçu)

| Pilier | Outil | Source |
|---|---|---|
| Métriques | Prometheus + Grafana | Actuator/Micrometer, `prometheus-fastapi-instrumentator`, Envoy (Istio), daprd, Strimzi, RabbitMQ, CloudNativePG, métriques métier `crm_*` |
| Logs | Loki + Alloy (ELK en alternative) | logs JSON structurés avec `trace_id`, données personnelles masquées |
| Traces | OpenTelemetry → Tempo | applications, Envoy, daprd (traces propagées jusqu'à Kafka) |
| Topologie | Kiali | graphe du mesh, cadenas mTLS, répartition canary |

Détails en phase 5 dans `docs/supervision.md`.

## Lien avec le cours

| Notion du cours | Application dans l'architecture |
|---|---|
| Microservices : faible couplage, responsabilité unique, déploiement indépendant | 6 services, chacun avec son domaine, son API `/api/v1`, sa base, son image et son Deployment |
| API REST | API versionnées documentées en OpenAPI, entrée par la gateway |
| Une base de données par microservice | 5 clusters PostgreSQL + Redis, aucune base partagée (ADR 0004) |
| Communication asynchrone, Pub/Sub | Kafka (journal d'événements) et RabbitMQ (files de travail) via Dapr (ADR 0003) |
| Dapr : sidecar, abstraction du broker | le code publie sur `crm-events` / `crm-notifications`, le broker est choisi par un YAML |
| Istio : service mesh, mTLS, routage | sidecar Envoy, mTLS STRICT, Gateway, VirtualService (ADR 0002) |
| Dapr et Istio complémentaires | Dapr = productivité du développeur ; Istio = connectivité et sécurité |
| Kubernetes : Pods, Deployments, Services, PVC | section 7 ; détails en phase 2 |
| Observabilité : logs, métriques, traces | section 8 ; détails en phase 5 |
