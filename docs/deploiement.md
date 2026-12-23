# Déploiement sur Kubernetes et stratégies de mise en production

Ce document décrit comment le CRM est déployé sur Kubernetes (phases 2 à 4) et comment
chaque stratégie de déploiement vue en cours est démontrée : **Rolling update, Canary,
Blue-Green, Shadowing**, plus l'injection de pannes.

## 1. Démarrage en une commande

```bash
make up            # cluster kind + plateforme + build + chargement des images + déploiement
make status        # état des pods de tous les namespaces du projet
make e2e           # scénario de bout en bout via l'Istio Ingress Gateway (http://localhost:9080)
make ui            # port-forwards vers Grafana, Kiali, Argo CD, RabbitMQ, Mailpit, Dapr...
make down          # supprime le cluster (les caches d'images sont conservés)
```

`make up` enchaîne :

| Étape | Commande | Contenu |
|---|---|---|
| Cluster | `scripts/bootstrap-cluster.sh` | kind 1 control-plane + 2 workers (Kubernetes 1.36.4), caches d'images, metrics-server, namespaces |
| Plateforme | `scripts/install-platform.sh` | Sealed Secrets, cert-manager, CloudNativePG, Strimzi, RabbitMQ Operator, Dapr, Istio, kube-prometheus-stack, Loki, Alloy, Tempo, Kiali, KEDA, Argo CD |
| Images | `make build load-images` | build des 7 images, `kind load docker-image` |
| Application | `make deploy` | `kubectl apply -k deploy/overlays/$(OVERLAY)` puis `deploy/istio` et `deploy/security` |

Profil léger (machine de 8 Go) : `make up OVERLAY=light LIGHT=1` (1 réplica par service,
ressources réduites, Loki/Alloy/Tempo non installés).

## 2. Organisation des manifests

```
deploy/
├── namespaces/          crm (injection Istio), crm-data, observability
├── base/                Kustomize : 1 dossier par service (Deployment, Service, ConfigMap, PDB, ServiceAccount)
├── overlays/
│   ├── dev/             images locales ou GHCR (tag mis à jour par la CI), suivi par Argo CD
│   ├── light/           = dev, 1 réplica, ressources réduites
│   └── prod/            3 réplicas, topologySpreadConstraints, images immuables ; prod/data : HA des données
├── data/                instances gérées par opérateurs (5 Cluster CNPG, Kafka + KafkaTopic, RabbitmqCluster, Redis, Mailpit)
├── secrets/             SealedSecrets chiffrés (générés par scripts/seal-secrets.sh)
├── autoscaling/         HPA + ScaledObjects KEDA (phase 6)
├── istio/               mTLS, JWT, AuthorizationPolicies, Gateway, VirtualServices, DestinationRules, démos
├── security/            NetworkPolicies (phase 7)
└── argocd/              app of apps (phase 7)
dapr/                    composants Dapr (Compose ET Kubernetes), Subscriptions, Resiliency
```

### Ce que contient chaque Deployment

| Exigence | Mise en œuvre |
|---|---|
| Ressources | `requests` / `limits` CPU et mémoire sur chaque conteneur (et sur les sidecars Dapr et Envoy) |
| Probes | `startupProbe` (démarrage JVM + migrations), `livenessProbe` (redémarrage si bloqué), `readinessProbe` (retrait du Service si la base est injoignable) |
| Sécurité | `runAsNonRoot`, UID 10001 (101 pour Nginx), `readOnlyRootFilesystem`, `capabilities: drop ALL`, `seccompProfile: RuntimeDefault`, `allowPrivilegeEscalation: false` |
| Labels | `app` et `version` (utilisés par Istio pour les subsets v1/v2 et par Kiali) |
| Haute disponibilité | 2 réplicas minimum (3 en prod), `PodDisruptionBudget` `minAvailable: 1` |
| Configuration | `ConfigMap` (`envFrom`) ; secrets via `secretKeyRef` vers des Secrets issus de SealedSecrets |
| Service | `ClusterIP` sur le port nommé `http` (8080) |
| Rolling update | `maxSurge: 1`, `maxUnavailable: 0`, `revisionHistoryLimit: 5` |

Pod applicatif type dans le namespace `crm` : 3 conteneurs (application, `daprd`,
`istio-proxy`). `holdApplicationUntilProxyStarts: true` garantit qu'Envoy est prêt avant
l'application et le sidecar Dapr.

### Types de Services utilisés

- **ClusterIP** : tous les microservices (joignables seulement dans le cluster).
- **NodePort** : l'Istio Ingress Gateway (30080), publiée par kind sur `localhost:9080`.
- **LoadBalancer** : en cloud (variante Terraform), la Gateway reçoit une IP publique ; sur
  kind on s'en passe (pas de fournisseur de load balancer).

### Volumes persistants

Chaque instance PostgreSQL (CloudNativePG), Kafka (Strimzi), RabbitMQ et Redis a son
`PersistentVolumeClaim` (StorageClass `standard` de kind, provisionneur local-path). Supprimer
un pod ne perd pas les données : le PVC est rattaché au nouveau pod.

## 3. Stratégies de déploiement

| Stratégie | Principe | Risque | Complexité | Temps d'arrêt | Retour arrière | Démo |
|---|---|---|---|---|---|---|
| **Rolling update** | remplacer les pods un par un | moyen (tous les utilisateurs finissent sur la nouvelle version) | faible (natif Kubernetes) | aucun (`maxUnavailable: 0`) | `kubectl rollout undo` (quelques secondes) | `scripts/demo-rolling-update.sh` |
| **Canary** | envoyer une petite part du trafic (10 %) à la nouvelle version, puis augmenter | faible (exposition limitée, mesurée) | moyenne (Istio : poids) | aucun | poids remis à 100/0, instantané | `scripts/demo-canary.sh` |
| **Blue-Green** | deux environnements complets, bascule de 100 % du trafic d'un coup | faible si green est testé avant | moyenne, coût double pendant la bascule | aucun | rebascule instantanée sur blue | `scripts/demo-blue-green.sh` |
| **Shadowing (mirroring)** | copie du trafic réel vers la nouvelle version, réponses ignorées | nul pour l'utilisateur (attention aux écritures) | élevée (effets de bord à neutraliser) | aucun | arrêt du mirroring | `scripts/demo-shadowing.sh` |

### 3.1 Rolling update et rollback (natif Kubernetes)

```bash
bash scripts/demo-rolling-update.sh customer-service
```

Le script envoie des requêtes en continu pendant la mise à jour et compte les erreurs
(attendu : 0), affiche `kubectl rollout history`, puis exécute `kubectl rollout undo` :
l'ancien ReplicaSet est réutilisé, sans reconstruire d'image.

### 3.2 Canary 90/10 → 50/50 → 100 (Istio)

```bash
bash scripts/demo-canary.sh          # déploie customer-service v2, puis fait varier les poids
bash scripts/demo-canary.sh rollback # tout le trafic sur v1
```

- `deploy/istio/destinationrules.yaml` déclare les subsets `v1` / `v2` (label `version`).
- `deploy/istio/virtualservices.yaml` (`customer-service`) porte les poids ; chaque route
  ajoute l'en-tête `x-crm-version` pour compter qui a répondu.
- Visualisation : Kiali (graphe « Versioned app », pourcentages sur les arêtes) et le
  dashboard Grafana « CRM · Service mesh » (panneau « Répartition canary »).
- Le poids est indépendant du nombre de pods (contrairement à un canary « par réplicas »).
- Option non retenue : Argo Rollouts pour automatiser la progression sur critère Prometheus
  (taux d'erreurs, latence) ; le principe est le même, piloté par un contrôleur.

### 3.3 Blue-Green sur le frontend

```bash
bash scripts/demo-blue-green.sh            # déploie green, aperçu via en-tête, puis bascule
bash scripts/demo-blue-green.sh rollback   # retour immédiat sur blue
```

Green (`frontend-green`, label `version: v2`) est d'abord testé en privé avec l'en-tête
`x-crm-preview: green`, puis la route par défaut du VirtualService `frontend` passe de `v1`
à `v2` : une seule modification, effet immédiat. Blue reste déployé pour le retour arrière.

### 3.4 Shadowing sur sales-service

```bash
bash scripts/demo-shadowing.sh       # sales-service v2 reçoit une copie des GET
bash scripts/demo-shadowing.sh stop
```

Seules les **lectures** (GET) sont copiées : copier les écritures créerait des doublons dans
la base partagée par v1 et v2. Les réponses de v2 sont jetées par Envoy ; le journal d'accès
Envoy de v2 prouve qu'il a bien reçu les copies.

### 3.5 Injection de pannes (résilience)

```bash
bash scripts/demo-fault-injection.sh delay   # +3 s sur 50 % des appels au tableau de bord
bash scripts/demo-fault-injection.sh abort   # 30 % de 503 sur customer-service
bash scripts/demo-fault-injection.sh stop
```

Permet de vérifier les timeouts et retries (VirtualService), le circuit breaker
(`outlierDetection` des DestinationRules), les alertes (taux de 5xx) et le comportement du
frontend.

## 4. Captures d'écran à prendre (rapport)

1. `kubectl get pods -A` : tous les pods `Running` / `Ready` (3 conteneurs par pod applicatif).
2. Terminal du rolling update : 0 erreur pendant la mise à jour, puis `rollout undo`.
3. Kiali : graphe avec cadenas mTLS et répartition 90/10 du canary.
4. Sortie de `demo-canary.sh` (90/10, 50/50, 0/100) et du blue-green (bascule).
5. Journal d'accès Envoy de sales-service v2 pendant le shadowing.

## Lien avec le cours

- **Kubernetes** : Pods, Deployments, ReplicaSets (historique des révisions), Services
  ClusterIP / NodePort / LoadBalancer, PV/PVC, ConfigMaps, Secrets, probes, limites de
  ressources, rolling update et rollback.
- **Types de déploiements** : Rolling, Canary, Blue-Green et Shadowing démontrés avec scripts,
  tableau comparatif risque / complexité / temps d'arrêt ci-dessus.
- **Istio** : gestion du trafic (routage pondéré, mirroring, injection de pannes, retries,
  circuit breaker) sans modifier le code des services.
- **Microservices & DevOps** : chaque service se déploie indépendamment ; IaC (Kustomize, Helm).
