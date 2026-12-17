# Catalogue des événements

Toute communication asynchrone passe par l'**API Pub/Sub de Dapr**. Les messages sont au
format **CloudEvents 1.0** (format par défaut de Dapr). Ce document est le contrat entre
producteurs et consommateurs : toute évolution d'un événement doit y être reportée.

## 1. Composants Pub/Sub (noms logiques)

Le code ne connaît que ces deux noms. Le broker réel est choisi par le fichier YAML du
composant Dapr (ADR 0003).

| Composant (nom logique) | Broker par défaut | Fichier | Usage |
|---|---|---|---|
| `crm-events` | Kafka (Strimzi, KRaft) | `dapr/components/pubsub-kafka.yaml` | événements métier, rétention, rejouables |
| `crm-notifications` | RabbitMQ | `dapr/components/pubsub-rabbitmq.yaml` | commandes de notification, file de travail + DLQ |
| `crm-notifications` (variante) | Redis Streams | `dapr/components/pubsub-redis.yaml` | démo d'abstraction |
| `crm-notifications` (variante) | AWS SNS/SQS | `dapr/components/pubsub-aws-sqs.yaml` | démo d'abstraction (identifiants lus dans un Secret) |

Les trois fichiers `crm-notifications` portent le **même `metadata.name`** : un seul est
appliqué à la fois, et `scripts/switch-broker.sh` passe de l'un à l'autre sans modifier ni
reconstruire le code.

## 2. Enveloppe CloudEvents

Exemple de message tel qu'il circule dans Kafka :

```json
{
  "specversion": "1.0",
  "id": "0b8f6a52-7d3c-4c0e-9a51-3f1c2e9d8a10",
  "source": "sales-service",
  "type": "crm.sales.opportunity-won.v1",
  "subject": "opportunity/42",
  "time": "2026-12-17T10:15:30.123Z",
  "datacontenttype": "application/json",
  "traceparent": "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
  "topic": "crm.sales.opportunity-won",
  "pubsubname": "crm-events",
  "data": {
    "opportunityId": 42,
    "customerId": 7,
    "customerName": "Acme SARL",
    "ownerId": 3,
    "amount": 15000.00,
    "currency": "TND",
    "wonAt": "2026-12-17T10:15:30.000Z"
  }
}
```

| Attribut | Règle |
|---|---|
| `id` | UUID généré **par le producteur** au moment de l'écriture dans l'outbox. Stable en cas de réémission : c'est la **clé d'idempotence**. Pour que Dapr conserve cet `id`, le relais publie l'enveloppe complète avec `Content-Type: application/cloudevents+json`. |
| `source` | `app-id` Dapr du producteur. |
| `type` | `crm.<domaine>.<événement>.v<version>`. |
| `subject` | `<agrégat>/<identifiant>` : sert aussi de **clé de partition Kafka** (métadonnée `partitionKey`) pour garantir l'ordre des événements d'un même agrégat. |
| `traceparent` | propagé par Dapr (W3C Trace Context) : la trace va du frontend jusqu'aux consommateurs. |
| `data` | charge utile métier décrite ci-dessous. **Minimiser les données personnelles** (RGPD) : identifiants plutôt que contenus. |

## 3. Événements métier (`crm-events`, Kafka)

| Topic | Producteur | Consommateurs | Déclencheur |
|---|---|---|---|
| `crm.auth.user-created` | auth-service | notification-service, analytics-service | création d'un compte |
| `crm.customer.created` | customer-service | analytics-service | création d'un client |
| `crm.customer.updated` | customer-service | analytics-service | modification d'un client |
| `crm.customer.deleted` | customer-service | sales-service, activity-service, analytics-service | suppression ou droit à l'oubli |
| `crm.sales.lead-created` | sales-service | analytics-service | création d'un lead |
| `crm.sales.opportunity-stage-changed` | sales-service | analytics-service | création d'une opportunité (`fromStage` = null) et tout changement d'étape |
| `crm.sales.opportunity-won` | sales-service | activity-service, notification-service, analytics-service | passage à `WON` |
| `crm.sales.opportunity-lost` | sales-service | analytics-service | passage à `LOST` |
| `crm.activity.task-due` | activity-service | notification-service, analytics-service | échéance d'une tâche atteinte |

Configuration des topics (déclarés en `KafkaTopic` Strimzi, phase 2) : 3 partitions,
rétention 7 jours, facteur de réplication 1 en profil léger et 3 en profil prod.

### 3.1 `crm.auth.user-created` (v1)

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "title": "UserCreated",
  "type": "object",
  "required": ["userId", "role", "createdAt"],
  "properties": {
    "userId": { "type": "integer" },
    "fullName": { "type": "string" },
    "email": { "type": "string", "format": "email", "description": "Donnée personnelle : utilisée uniquement pour l'e-mail de bienvenue, jamais journalisée en clair" },
    "role": { "enum": ["ADMIN", "MANAGER", "COMMERCIAL"] },
    "createdAt": { "type": "string", "format": "date-time" }
  }
}
```

### 3.2 `crm.customer.created` et `crm.customer.updated` (v1)

```json
{
  "title": "CustomerCreated / CustomerUpdated",
  "type": "object",
  "required": ["customerId", "name", "ownerId", "occurredAt"],
  "properties": {
    "customerId": { "type": "integer" },
    "name": { "type": "string", "description": "Raison sociale de l'entreprise" },
    "industry": { "type": "string" },
    "city": { "type": "string" },
    "ownerId": { "type": "integer", "description": "Commercial responsable" },
    "occurredAt": { "type": "string", "format": "date-time" }
  }
}
```

### 3.3 `crm.customer.deleted` (v1)

```json
{
  "title": "CustomerDeleted",
  "type": "object",
  "required": ["customerId", "reason", "occurredAt"],
  "properties": {
    "customerId": { "type": "integer" },
    "reason": { "enum": ["DELETED", "GDPR_ERASURE"], "description": "GDPR_ERASURE = droit à l'oubli : chaque consommateur purge ou anonymise ses données liées" },
    "requestedBy": { "type": "integer", "description": "Utilisateur à l'origine de la demande (traçabilité)" },
    "occurredAt": { "type": "string", "format": "date-time" }
  }
}
```

Réaction attendue :

| Consommateur | Action |
|---|---|
| sales-service | anonymise le nom du client dénormalisé dans les leads et opportunités (les montants restent pour les statistiques) |
| activity-service | supprime les activités liées au client (notes et comptes rendus peuvent contenir des données personnelles) |
| analytics-service | supprime le client de sa copie locale, conserve les agrégats anonymes |

### 3.4 `crm.sales.lead-created` (v1)

```json
{
  "title": "LeadCreated",
  "type": "object",
  "required": ["leadId", "ownerId", "source", "occurredAt"],
  "properties": {
    "leadId": { "type": "integer" },
    "ownerId": { "type": "integer" },
    "source": { "enum": ["WEBSITE", "REFERRAL", "EVENT", "COLD_CALL", "OTHER"] },
    "occurredAt": { "type": "string", "format": "date-time" }
  }
}
```

### 3.5 `crm.sales.opportunity-stage-changed` (v1)

```json
{
  "title": "OpportunityStageChanged",
  "type": "object",
  "required": ["opportunityId", "customerId", "ownerId", "toStage", "amount", "occurredAt"],
  "properties": {
    "opportunityId": { "type": "integer" },
    "customerId": { "type": "integer" },
    "ownerId": { "type": "integer" },
    "fromStage": { "enum": ["NEW", "QUALIFIED", "PROPOSAL", "NEGOTIATION", "WON", "LOST", null], "description": "null à la création de l'opportunité" },
    "toStage": { "enum": ["NEW", "QUALIFIED", "PROPOSAL", "NEGOTIATION", "WON", "LOST"] },
    "amount": { "type": "number", "minimum": 0 },
    "currency": { "type": "string", "default": "TND" },
    "occurredAt": { "type": "string", "format": "date-time" }
  }
}
```

### 3.6 `crm.sales.opportunity-won` et `crm.sales.opportunity-lost` (v1)

```json
{
  "title": "OpportunityWon / OpportunityLost",
  "type": "object",
  "required": ["opportunityId", "customerId", "ownerId", "amount", "occurredAt"],
  "properties": {
    "opportunityId": { "type": "integer" },
    "title": { "type": "string" },
    "customerId": { "type": "integer" },
    "customerName": { "type": "string" },
    "ownerId": { "type": "integer" },
    "amount": { "type": "number", "minimum": 0 },
    "currency": { "type": "string", "default": "TND" },
    "lostReason": { "type": "string", "description": "Uniquement pour opportunity-lost" },
    "occurredAt": { "type": "string", "format": "date-time" }
  }
}
```

### 3.7 `crm.activity.task-due` (v1)

```json
{
  "title": "TaskDue",
  "type": "object",
  "required": ["activityId", "assigneeId", "dueAt"],
  "properties": {
    "activityId": { "type": "integer" },
    "title": { "type": "string" },
    "assigneeId": { "type": "integer" },
    "customerId": { "type": ["integer", "null"] },
    "opportunityId": { "type": ["integer", "null"] },
    "dueAt": { "type": "string", "format": "date-time" }
  }
}
```

activity-service publie `task-due` via une tâche périodique. Avec plusieurs réplicas, une
seule émission par tâche est garantie par une mise à jour atomique
(`UPDATE ... SET reminder_sent = true WHERE reminder_sent = false RETURNING ...`) suivie de
l'écriture dans l'outbox.

## 4. Commandes de notification (`crm-notifications`, RabbitMQ)

Produites et consommées par notification-service (traduction événement → commande, puis
worker). Ce sont des **commandes** : chacune doit être exécutée une fois.

| Topic (exchange RabbitMQ) | Contenu | Traitement |
|---|---|---|
| `notifications.email` | destinataire, modèle, variables | envoi SMTP (MailHog en local) |
| `notifications.inapp` | utilisateur, titre, message, lien | stockage dans Redis (state store), lu par `GET /api/v1/notifications` |
| `notifications.dlq` | message en échec + raison | dead-letter : inspection manuelle dans la console RabbitMQ |

```json
{
  "title": "EmailNotificationCommand",
  "type": "object",
  "required": ["notificationId", "to", "template", "variables"],
  "properties": {
    "notificationId": { "type": "string", "format": "uuid" },
    "to": { "type": "string", "format": "email" },
    "template": { "enum": ["WELCOME", "OPPORTUNITY_WON", "TASK_DUE"] },
    "variables": { "type": "object" },
    "causationId": { "type": "string", "description": "id du CloudEvent métier à l'origine de la commande" }
  }
}
```

```json
{
  "title": "InAppNotificationCommand",
  "type": "object",
  "required": ["notificationId", "userId", "title", "message"],
  "properties": {
    "notificationId": { "type": "string", "format": "uuid" },
    "userId": { "type": "integer" },
    "title": { "type": "string" },
    "message": { "type": "string" },
    "link": { "type": "string" },
    "causationId": { "type": "string" }
  }
}
```

Pour l'e-mail, notification-service a besoin de l'adresse du destinataire. Seul
`user-created` la transporte (e-mail de bienvenue). Pour `opportunity-won` et `task-due`,
il l'obtient par **Dapr service invocation** vers auth-service (`GET /api/v1/users/{id}`),
au lieu de la répéter dans chaque événement (minimisation RGPD).

Dead-letter : le composant `pubsub-rabbitmq.yaml` active `enableDeadLetter` ; la
`Subscription` Dapr déclare `deadLetterTopic: notifications.dlq`. Les réessais suivent la
politique `Resiliency` de Dapr (phase 3).

## 5. Règles de traitement

1. **Publication fiable (outbox)** : l'événement est inséré dans la table `outbox` dans la
   même transaction que la modification métier ; un relais le publie via
   `POST http://localhost:3500/v1.0/publish/<pubsub>/<topic>` puis le marque publié
   (ADR 0007).
2. **Idempotence** : avant traitement, le consommateur écrit la clé
   `processed:<service>:<cloudevent-id>` dans le state store Redis avec une
   **concurrence first-write** (ETag) et un TTL de 7 jours (égal à la rétention Kafka). Si la
   clé existe déjà, le message est acquitté sans être retraité.
3. **Réponse au sidecar** : `200` = traité (ou déjà traité), `{"status": "RETRY"}` = erreur
   transitoire, `{"status": "DROP"}` = message invalide (envoyé en dead-letter).
4. **Ordre** : garanti par agrégat (clé de partition = `subject`), pas globalement. Les
   consommateurs doivent tolérer un léger désordre (exemple : analytics ignore un changement
   d'étape plus ancien que l'état connu).
5. **Évolution des schémas** : ajout de champ optionnel = compatible, même version. Champ
   supprimé ou renommé = nouvelle version (`.v2`) publiée en parallèle pendant la migration.
6. **Abonnements déclaratifs** : en Kubernetes, les abonnements sont des ressources
   `Subscription` Dapr (`deploy/base/<service>/subscriptions.yaml`), versionnées dans Git.

## Lien avec le cours

| Notion du cours | Application |
|---|---|
| Communication asynchrone, Pub/Sub | producteurs et consommateurs découplés dans le temps et dans l'espace |
| Dapr : abstraction du broker | noms logiques `crm-events` / `crm-notifications`, broker choisi par YAML, `switch-broker.sh` |
| Kafka vs RabbitMQ | journal d'événements rejouable vs file de travail avec accusé de réception et DLQ |
| AWS SQS | composant `pubsub.aws.snssqs` d'exemple, identifiants dans un Secret Kubernetes |
| Une base par microservice | les données des autres domaines arrivent par événements (copies locales dénormalisées) |
| Fiabilité | outbox transactionnelle, livraison « au moins une fois », consommateurs idempotents |
| RGPD | minimisation des données dans les événements, `customer.deleted` avec `GDPR_ERASURE` |
| Observabilité (traces) | `traceparent` propagé dans chaque CloudEvent |
