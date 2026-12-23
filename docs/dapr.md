# Dapr : abstraction des briques techniques

Dapr 1.19.3 tourne en **sidecar** (`daprd`) à côté de chaque microservice. Le code ne parle
qu'à `http://localhost:3500` ; les briques réelles (Kafka, RabbitMQ, Redis, Secrets
Kubernetes) sont décrites par des **composants YAML** et peuvent être remplacées sans
reconstruire d'image.

## 1. Installation sur Kubernetes

```bash
bash scripts/install-platform.sh dapr   # chart Helm dapr 1.19.3 + dapr-dashboard 0.15.0
dapr status -k                          # plan de contrôle : operator, sidecar-injector, placement, scheduler, sentry
dapr dashboard -k                       # tableau de bord (ou « make ui » -> http://localhost:8088)
dapr list -k                            # applications Dapr (tous namespaces)
```

Valeurs Helm : `infra/helm/dapr-values.yaml` (logs JSON, métriques Prometheus,
**mTLS Dapr désactivé** car Istio chiffre déjà tout le trafic, ADR 0002).

Le sidecar est injecté par annotation dans chaque Deployment (`deploy/base/<svc>/deployment.yaml`) :

```yaml
dapr.io/enabled: "true"
dapr.io/app-id: "customer-service"   # = nom du service
dapr.io/app-port: "8080"
dapr.io/config: "crm-config"         # traçage OpenTelemetry vers Tempo, métriques
dapr.io/sidecar-cpu-request / memory-limit ...
```

## 2. Composants (`dapr/kubernetes/`, appliqués par Kustomize dans `crm`)

| Nom logique (vu par le code) | Type | Brique réelle | Usage |
|---|---|---|---|
| `crm-events` | `pubsub.kafka` | Kafka Strimzi `crm-kafka` (KRaft) | événements métier `crm.<domaine>.<événement>` |
| `crm-notifications` | `pubsub.rabbitmq` (défaut) | RabbitMQ Operator `rabbitmq` | commandes `notifications.email` / `notifications.inapp` |
| `statestore-redis` | `state.redis` | Redis 8.6 | idempotence des consommateurs, notifications in-app, cache du tableau de bord |
| `crm-secrets` | `secretstores.kubernetes` | Secrets Kubernetes (issus des SealedSecrets) | mots de passe RabbitMQ / Redis référencés par `secretKeyRef` |

Les composants Docker Compose (`dapr/components/`) portent **les mêmes noms** : le code
est identique en local et sur Kubernetes, seule l'adresse des brokers change.

`scopes:` limite chaque composant aux applications qui en ont besoin (par exemple
`crm-notifications` n'est chargé que par notification-service, qui publie et consomme
lui-même ces commandes ; le state store n'est pas chargé par auth-service ni customer-service).

## 3. Building blocks utilisés

| Building block | API appelée par le code | Exemple dans le projet |
|---|---|---|
| **Pub/Sub** | `POST /v1.0/publish/crm-events/crm.sales.opportunity-won` | relais outbox des services Java et Python |
| **Abonnements déclaratifs** | `Subscription` (`dapr/subscriptions/*.yaml`) | `notification-opportunity-won` → `POST /events/opportunity-won` |
| **State store** | `GET/POST /v1.0/state/statestore-redis` | clé d'idempotence = `id` du CloudEvent, TTL 7 jours |
| **Service invocation** | `GET /v1.0/invoke/customer-service/method/api/v1/customers/{id}` | sales-service vérifie qu'un client existe avant de créer une opportunité |
| **Secrets** | `secretKeyRef` dans les composants | mot de passe Redis / RabbitMQ |
| **Observabilité** | automatique | traces W3C vers Tempo, métriques `dapr_*` dans Prometheus |

## 4. Résilience (`dapr/components/resiliency.yaml`)

| Politique | Cible | Effet |
|---|---|---|
| `timeouts.general: 5s` | invocations vers auth-service et customer-service | coupe les appels trop longs |
| `retries.invokeRetry` (3 × 200 ms) | service invocation | absorbe un redémarrage de pod |
| `retries.pubsubRetry` (exponentiel, 5 essais, max 10 s) | `crm-events`, `crm-notifications` (entrée et sortie) | un consommateur en panne passagère ne perd rien |
| `circuitBreakers.defaultCB` (5 échecs consécutifs → ouvert 30 s) | invocations et publications | évite d'insister sur un service tombé |

Après épuisement des réessais, le message part dans le **dead-letter topic** de
l'abonnement (`deadLetterTopic: crm.deadletter`, topic Kafka créé par Strimzi). Il reste
consultable :

```bash
kubectl -n crm-data exec crm-kafka-dual-role-0 -- bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic crm.deadletter --from-beginning --timeout-ms 5000
```

Démo : couper activity-service (`kubectl -n crm scale deploy/activity-service --replicas=0`),
gagner une opportunité, observer les réessais dans les logs du sidecar de sales-service
puis, une fois le service rallumé, la création de la tâche de kick-off (le message Kafka
n'est pas perdu, l'offset n'a pas avancé).

## 5. Démo clé : changer de broker sans toucher au code

```bash
bash scripts/switch-broker.sh redis      # crm-notifications -> Redis Streams
bash tests/e2e/scenario.sh               # le scénario passe toujours (MODE=k8s)
bash scripts/switch-broker.sh rabbitmq   # retour à RabbitMQ
```

Ce que fait le script :

1. applique `dapr/kubernetes/brokers/pubsub-<broker>.yaml` (même `metadata.name:
   crm-notifications`, autre `spec.type`) ;
2. redémarre les pods qui utilisent le composant (le sidecar relit ses composants au
   démarrage) ;
3. **aucune image n'est reconstruite**, aucun fichier de `services/` ne change.

Variantes : `--compose` (environnement Docker Compose) et `--gitops` (modifie
`dapr/kustomization.yaml` ; Argo CD applique après le `git push`, un `kubectl apply` manuel
étant annulé par le self-heal).

| Broker | Fichier | Remarque |
|---|---|---|
| RabbitMQ (défaut) | `brokers/pubsub-rabbitmq.yaml` | exchange `notifications.email` (fanout), files durables par application, KEDA mesure leur profondeur |
| Redis Streams | `brokers/pubsub-redis.yaml` | réutilise le Redis du state store, aucun conteneur en plus |
| AWS SQS/SNS | `brokers/pubsub-aws-sqs.yaml` | exige un Secret `aws-credentials` (non fourni) ; illustre le passage au cloud managé |

Limite assumée : le ScaledObject KEDA de notification-service lit la profondeur des files
RabbitMQ ; après bascule vers Redis, seul son déclencheur CPU reste pertinent (adapter le
déclencheur `redis-streams` de KEDA si la bascule devenait permanente).

## 6. Cohabitation Dapr + Istio (point de l'ADR 0002 vérifié)

- `holdApplicationUntilProxyStarts: true` (Istio) : Envoy démarre avant `daprd` et
  l'application, sinon `daprd` ne joint pas le plan de contrôle Dapr ni Kafka au démarrage.
- Le port de métriques de `daprd` (9090) est exclu de la capture entrante
  (`traffic.sidecar.istio.io/excludeInboundPorts: "9090"`) : Prometheus le collecte en clair
  sans certificat Istio.
- Le port 50002 (gRPC interne entre sidecars Dapr pour la service invocation) est autorisé
  par une `AuthorizationPolicy` restreinte au namespace `crm`.
- mTLS de Dapr désactivé : un seul chiffrement (Istio), pas de double TLS.

## Lien avec le cours

- **Dapr** : sidecar, building blocks (Pub/Sub, State, Service invocation, Secrets),
  composants interchangeables, résilience déclarative, observabilité intégrée.
- **Microservices** : couplage faible par événements ; le code ignore le broker (Kafka,
  RabbitMQ, Redis ou SQS), ce qui est démontré par `switch-broker.sh`.
- **Kafka vs RabbitMQ** : journal d'événements rejouable (Kafka, analytics) contre file de
  travail avec acquittement (RabbitMQ, envoi d'e-mails), comparés dans l'ADR 0003.
- **Résilience** : retries, timeouts, circuit breaker et dead-letter queue, sans code.
