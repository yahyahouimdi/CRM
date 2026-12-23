# ADR 0010 : HPA natif et KEDA, un seul autoscaler par Deployment

- Statut : accepté
- Date : 2026-12-23

## Contexte

Le CPU ne reflète pas toujours la charge : notification-service peut être peu chargé en CPU
alors que des centaines de commandes d'e-mail attendent dans RabbitMQ, et analytics-service
peut prendre du retard (lag Kafka) sans saturer.

## Décision

- **HPA `autoscaling/v2`** (CPU 70 %, 2 à 8 pods ; pas de métrique mémoire : la JVM ne rend pas sa mémoire, le HPA ne redescendrait jamais) pour customer-service,
  sales-service et activity-service.
- **KEDA 2.21** pour notification-service (longueur des files RabbitMQ créées par Dapr +
  CPU) et analytics-service (lag du consumer group Kafka + CPU). KEDA génère lui-même un HPA :
  le CPU est donc un déclencheur du même `ScaledObject`, et non un second HPA, car deux HPA
  sur un même Deployment se disputeraient le nombre de réplicas.
- analytics-service est limité à 3 réplicas : les topics ont 3 partitions, un 4e consommateur
  resterait inactif.
- `behavior` : montée immédiate, descente après 120 s de stabilisation (pas d'effet « yo-yo »).
- Argo CD ignore `spec.replicas` des Deployments (piloté par les autoscalers, pas par Git).

## Alternatives

- HPA sur métriques externes via prometheus-adapter : possible, mais configuration plus
  complexe que les déclencheurs KEDA prêts à l'emploi.
- Vertical Pod Autoscaler : ajuste les requests, ne répond pas aux pics.

## Conséquences

- Le profil léger abaisse le minimum à 1 réplica (patch de l'overlay `light`).
- Démonstration reproductible : `make load-test` (k6) + `kubectl get hpa -w`.

## Lien avec le cours

Supervision « qui agit » : la métrique (monitoring) déclenche une action automatique
(scale-out / scale-in). HPA et limites de ressources Kubernetes.
