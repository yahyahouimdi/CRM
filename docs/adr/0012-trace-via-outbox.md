# ADR 0012 : propager le contexte de trace à travers l'outbox

- Statut : accepté
- Date : 2026-12-23

## Contexte

Avec l'outbox (ADR 0007), l'événement n'est pas publié pendant la requête HTTP mais par un
relais, quelques centaines de millisecondes plus tard. Sans précaution, la trace distribuée
s'arrête dans le service émetteur : impossible de suivre une requête
Gateway -> sales-service -> Kafka -> analytics-service dans Tempo.

## Décision

- Le filtre HTTP garde l'en-tête W3C `traceparent` reçu (posé par Envoy) ; l'`EventPublisher`
  le stocke dans la ligne d'outbox (colonne `traceparent`, migrations Flyway V2/V3).
- Le relais renvoie ce `traceparent` à Dapr en publiant : le span de publication de Dapr, la
  livraison Kafka et l'appel du consommateur deviennent des enfants de la requête d'origine.
- Les spans sont produits par Envoy (Istio) et par les sidecars Dapr (OTLP vers Tempo) : aucun
  SDK de tracing dans le code métier.

## Alternatives

- SDK OpenTelemetry dans chaque service : spans plus fins, mais dépendances et configuration
  dans 6 services ; possible amélioration.
- Publier directement pendant la requête : perd la garantie de l'outbox.

## Conséquences

- Une colonne de 55 caractères par événement, sans donnée personnelle.
- La trace est continue, y compris si l'événement est publié avec retard (sidecar indisponible).

## Lien avec le cours

Observabilité cloud native (traces distribuées), cohérence entre microservices (outbox).
