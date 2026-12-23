# ADR 0008 : Sealed Secrets pour versionner les secrets dans Git

- Statut : accepté
- Date : 2026-12-23

## Contexte

En GitOps, Git est la source unique de vérité : les Secrets Kubernetes (mots de passe des
bases, de RabbitMQ, de Redis, clé de signature des JWT, compte Grafana) doivent donc être dans
le dépôt, mais **jamais en clair**.

## Décision

- **Bitnami Sealed Secrets 0.41.2** : `scripts/seal-secrets.sh` génère des valeurs aléatoires
  (gardées dans `.secrets/`, ignoré par Git), crée les Secrets en mémoire et les chiffre avec
  la clé publique du contrôleur (`kubeseal`). Seuls les `SealedSecret` chiffrés sont committés
  (`deploy/secrets/<namespace>/`).
- La clé privée du contrôleur est sauvegardée hors Git (`.secrets/sealed-secrets-key.yaml`) et
  restaurée par `install-platform.sh` quand le cluster est recréé.
- Les mêmes identifiants de base sont scellés deux fois : dans `crm-data` (initialisation
  CloudNativePG) et dans `crm` (connexion du service), car un pod ne lit que les Secrets de son
  namespace.
- Image : `docker.io/bitnami/sealed-secrets-controller`. Elle est publiée par le projet
  Sealed Secrets lui-même (bitnami-labs) et maintenue ; ce n'est pas une image du catalogue
  d'applications Bitnami retiré en 2025.

## Alternatives

- **SOPS + age** : chiffrement des fichiers, déchiffrement par Argo CD (plugin) ; plus souple
  (plusieurs clés), mais plus de pièces à installer et à expliquer.
- **External Secrets + coffre (Vault, AWS Secrets Manager)** : la bonne cible en production
  cloud ; trop lourd pour un cluster local.

## Conséquences

- Un `SealedSecret` n'est déchiffrable que par le contrôleur qui détient la clé : perdre la
  clé oblige à relancer `seal-secrets.sh` et à committer les nouveaux fichiers.
- Rotation : modifier `.secrets/k8s.env`, relancer le script, committer, Argo CD applique.

## Lien avec le cours

DevSecOps (sécurité dès le dépôt), GitOps (tout l'état désiré dans Git), Kubernetes
(Secrets), conformité ISO 27001 (gestion des secrets et des clés).
