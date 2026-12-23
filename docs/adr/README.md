# Décisions d'architecture (ADR)

Chaque ADR (Architecture Decision Record) suit le même plan court : **contexte, décision,
alternatives, conséquences, lien avec le cours**. Une décision n'est jamais modifiée : si
elle change, un nouvel ADR la remplace et l'ancien passe au statut « remplacé ».

| N° | Titre | Statut |
|---|---|---|
| [0001](0001-architecture-microservices.md) | Architecture microservices et découpage par domaine | accepté |
| [0002](0002-dapr-et-istio.md) | Dapr et Istio ensemble, mTLS assuré par Istio | accepté |
| [0003](0003-kafka-et-rabbitmq.md) | Kafka pour les événements, RabbitMQ pour les notifications, noms logiques Dapr | accepté |
| [0004](0004-base-par-service.md) | Une base de données par microservice, gérée par opérateur | accepté |
| [0005](0005-gitops-pull-argocd.md) | GitOps en mode Pull avec Argo CD | accepté |
| [0006](0006-kustomize-et-helm.md) | Kustomize pour nos services, Helm pour les composants tiers | accepté |
| [0007](0007-outbox-et-idempotence.md) | Outbox transactionnelle et consommateurs idempotents | accepté |
| [0008](0008-sealed-secrets.md) | Sealed Secrets pour versionner les secrets dans Git | accepté |
| [0009](0009-mailpit-cert-manager-caches.md) | Mailpit, cert-manager, caches d'images locaux | accepté |
| [0010](0010-autoscaling-hpa-keda.md) | HPA natif et KEDA, un seul autoscaler par Deployment | accepté |
| [0011](0011-istio-jwt-jwks.md) | Validation des JWT par Istio et accès d'istiod au JWKS | accepté |
| [0012](0012-trace-via-outbox.md) | Propager le contexte de trace à travers l'outbox | accepté |
| [0013](0013-journal-audit.md) | Journal d'audit des accès aux données clients | accepté |
