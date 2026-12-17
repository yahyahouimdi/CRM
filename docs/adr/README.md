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
