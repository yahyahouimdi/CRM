# ADR 0003 : Kafka pour les événements, RabbitMQ pour les notifications, noms logiques Dapr

- Statut : accepté
- Date : 2026-12-17

## Contexte

Le sujet cite Kafka, RabbitMQ et Redis, et le cours insiste sur l'**abstraction** de Dapr :
changer de broker en modifiant uniquement le YAML d'un composant. Ces brokers n'ont pas les
mêmes forces.

## Décision

1. **Kafka** (Strimzi, mode KRaft sans ZooKeeper) pour le **journal des événements métier**
   (`crm.<domaine>.<événement>`) : rétention, relecture (reconstruire les KPIs), plusieurs
   groupes de consommateurs, ordre par clé de partition.
2. **RabbitMQ** (Cluster Operator) pour les **files de travail** de notification
   (`notifications.email`, `notifications.inapp`) : une commande traitée une fois, accusé de
   réception, réessais, **dead-letter queue**, longueur de file utilisable par KEDA.
3. Le code n'utilise que des **noms logiques** de composants Dapr :
   - `crm-events` défini dans `pubsub-kafka.yaml` ;
   - `crm-notifications` défini dans `pubsub-rabbitmq.yaml`, et aussi dans
     `pubsub-redis.yaml` et `pubsub-aws-sqs.yaml` avec **le même `metadata.name`**.
4. `scripts/switch-broker.sh <rabbitmq|redis|aws-sqs>` applique la variante choisie puis
   redémarre notification-service : aucun rebuild, aucune ligne de code modifiée.
5. Aucun client Kafka ou RabbitMQ dans le code métier : uniquement
   `POST http://localhost:3500/v1.0/publish/...` et les abonnements Dapr.

## Alternatives

- **Kafka seul** : possible, mais pas de dead-letter native ni de démonstration de deux
  modèles de messagerie.
- **RabbitMQ seul** : pas de rétention ni de relecture des événements.
- **Noms de composants égaux au broker** (`pubsub-kafka` dans le code) : le nom du broker
  apparaît dans le code, ce qui contredit l'abstraction.

## Conséquences

- Deux brokers à exploiter et à superviser (lag Kafka, longueur de file RabbitMQ).
- La démo d'abstraction est réelle : on change le broker de notification-service en
  direct, le scénario e2e continue de passer.
- Le composant AWS SQS sert d'exemple : identifiants lus depuis un Secret Kubernetes via le
  secret store Dapr, jamais en clair.

## Lien avec le cours

Pub/Sub, communication asynchrone, Kafka, RabbitMQ, Redis, AWS SQS, abstraction Dapr du
broker.
