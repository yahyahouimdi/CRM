# ADR 0009 : Mailpit au lieu de MailHog, cert-manager, caches d'images locaux

- Statut : accepté
- Date : 2026-12-23

## Contexte

Le cahier des charges cite MailHog ; l'opérateur RabbitMQ exige des certificats pour ses
webhooks ; la connexion Internet du poste de développement est lente (~0,5 Mo/s) alors qu'un
cluster kind à 3 nœuds télécharge chaque image sur chaque nœud.

## Décision

1. **Mailpit 1.35** remplace MailHog (abandonné depuis 2020, plus de correctifs de sécurité).
   Mêmes ports (SMTP 1025, UI 8025) et même usage : voir les e-mails de notification-service
   et les alertes d'Alertmanager.
2. **cert-manager 1.22** est installé avant le RabbitMQ Cluster Operator 2.23, dont le
   manifeste déclare des `Certificate` / `Issuer` cert-manager.
3. **Caches « pull-through »** (`registry:3.0.0`, un par registre : docker.io, quay.io,
   ghcr.io, registry.k8s.io) sur le réseau Docker `kind`, déclarés aux nœuds par
   `/etc/containerd/certs.d/<registre>/hosts.toml`. Une image est téléchargée une seule fois
   pour les trois nœuds, et reste en cache quand le cluster est recréé.

## Alternatives

- Garder MailHog : image figée de 2020, refusée par la règle « images maintenues ».
- Webhooks RabbitMQ sans cert-manager : non supporté par le manifeste officiel.
- `kind load docker-image` de chaque image tierce : liste à maintenir à la main.

## Conséquences

- Un composant de plus (cert-manager), réutilisable (certificats TLS de la Gateway en prod).
- `REGISTRY_CACHE=0 make cluster` désactive les caches (machine avec bonne connexion).

## Lien avec le cours

Administration (exploitation et planification des ressources), conteneurisation (registres,
images), choix d'outils maintenus (sécurité).
