# ADR 0007 : Outbox transactionnelle et consommateurs idempotents

- Statut : accepté
- Date : 2026-12-17

## Contexte

Un service doit modifier sa base **et** publier un événement. Si l'application plante entre
les deux, la base et les autres services divergent. De plus, les brokers livrent « au moins
une fois » : un même message peut arriver deux fois.

## Décision

1. **Outbox** : dans la même transaction que la modification métier, le service insère
   l'événement dans sa table `outbox` (id UUID, topic, payload, `created_at`,
   `published_at`).
2. **Relais** : une tâche périodique lit les lignes non publiées
   (`FOR UPDATE SKIP LOCKED`, sûr avec plusieurs réplicas), publie via l'API Dapr
   (`/v1.0/publish`, enveloppe CloudEvent avec l'id de l'outbox) puis renseigne
   `published_at`. En cas d'échec, réessai au tour suivant.
3. **Idempotence** : chaque consommateur enregistre `processed:<service>:<id>` dans le state
   store Redis (concurrence first-write, TTL 7 jours) et ignore un id déjà vu.

## Alternatives

- **Publier après le commit sans outbox** : simple, mais l'événement est perdu si le
  service plante entre le commit et la publication.
- **Outbox native de Dapr** (state store transactionnel) : demande d'écrire les données
  métier via le state store Dapr plutôt que JPA/SQLAlchemy, ce qui limite les requêtes
  relationnelles.
- **Debezium (CDC)** : très robuste, mais un composant lourd de plus (Kafka Connect).

## Conséquences

- Aucun événement perdu, des doublons possibles mais sans effet.
- Léger délai de publication (intervalle du relais, environ 1 s).
- Une table de plus par service, purgée régulièrement.

## Lien avec le cours

Communication asynchrone fiable, Pub/Sub Dapr, state store Redis, une base par
microservice (cohérence à terme).
