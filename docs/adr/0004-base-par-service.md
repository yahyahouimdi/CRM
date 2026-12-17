# ADR 0004 : Une base de données par microservice, gérée par opérateur

- Statut : accepté
- Date : 2026-12-17

## Contexte

Le sujet impose « une base de données par microservice ». Il faut aussi décider comment
faire tourner ces bases dans Kubernetes de manière cloud native.

## Décision

1. Chaque service possède sa base et il est le **seul** à y accéder :
   `auth_db`, `customer_db`, `sales_db`, `activity_db`, `analytics_db` (PostgreSQL),
   Redis pour notification-service (state store Dapr) et comme cache d'analytics-service.
2. Les données d'un autre domaine sont obtenues par **Dapr service invocation** (lecture
   ponctuelle, exemple : sales-service vérifie un client) ou par **événements** (copie
   locale dénormalisée, exemple : nom du client dans les opportunités, utilisateurs dans
   analytics).
3. Sur Kubernetes, un **cluster CloudNativePG par service** (5 ressources `Cluster`, chacune
   avec son PVC et ses identifiants dans un Secret). Instance unique en dev et en profil
   léger, 3 instances (réplication) en prod.
4. En local (Docker Compose), une instance PostgreSQL par service.
5. Schémas gérés par **Flyway** (Java) et **Alembic** (Python), versionnés avec le code.

## Alternatives

- **Une instance PostgreSQL avec un schéma par service** : moins de ressources, mais un
  point de panne unique et la tentation de jointures entre schémas.
- **StatefulSets PostgreSQL écrits à la main** : pas de sauvegarde, de bascule ni de
  supervision intégrées.
- **Images Bitnami** : catalogue gratuit retiré en 2025, exclu.

## Conséquences

- Isolation des pannes et des montées de version, choix du stockage adapté à chaque besoin.
- Pas de transaction ni de jointure entre services : cohérence à terme par événements
  (ADR 0007).
- Coût mémoire de 5 bases : limites réduites dans le profil léger.

## Lien avec le cours

Une base par microservice, faible couplage ; Kubernetes : StatefulSet, PV/PVC, Secrets ;
approche cloud native par opérateurs.
