# Script de démonstration (soutenance, 10 à 15 minutes)

Toutes les commandes se lancent depuis la racine du dépôt, dans **Git Bash** (Windows) ou un
terminal Linux / macOS. Les durées sont indicatives.

**Ordre imposé** : les démos qui modifient le cluster à la main (Dapr, Istio, alerte)
passent **avant** l'activation de l'app of apps Argo CD. Ensuite, le self-heal d'Argo CD
annulerait certaines de ces modifications, comme il le doit.

## 0. Préparation (la veille, hors chronomètre)

```bash
# Overlay léger pour une VM Docker de 16 Go, observabilité complète (sinon : make up).
# Ne pas ajouter LIGHT=1 : il retire Loki et Tempo, nécessaires à la section 6.
# Fermer les autres conteneurs Docker : la pile occupe ~12 Go.
OVERLAY=light bash scripts/up.sh                 # 25 à 40 min la première fois
set -a; source .secrets/k8s.env; set +a          # identifiants générés (jamais commités)
MODE=k8s bash tests/e2e/scenario.sh               # vérification : 11 étapes vertes
```

Le jour J, 10 minutes avant :

```bash
set -a; source .secrets/k8s.env; set +a
bash scripts/ui.sh            # terminal 2 : port-forwards, à laisser ouvert
kubectl get pods -A | grep -v -E "Running|Completed"   # doit être vide
```

Onglets à ouvrir dans le navigateur :

| Onglet | URL |
|---|---|
| CRM | http://localhost:9080 |
| Grafana (dossier « CRM ») | http://localhost:3001 |
| Kiali | http://localhost:20001 |
| Mailpit | http://localhost:8025 |
| RabbitMQ | http://localhost:15672 |
| Argo CD | https://localhost:8443 |
| Dapr dashboard | http://localhost:8088 |

## 1. Architecture (1 min 30)

- Montrer le schéma du `README.md` : 6 microservices + frontend, une base par service, Kafka
  pour les événements métier, RabbitMQ pour les commandes de notification.
- Phrase clé : « **Dapr simplifie le développement, Istio gère la connectivité et la
  sécurité.** Le code ne connaît ni Kafka ni RabbitMQ, seulement l'API HTTP de Dapr. »

```bash
kubectl get pods -n crm          # 3 conteneurs par pod : application + daprd + istio-proxy
kubectl get pods -n crm-data     # PostgreSQL ×5 (CloudNativePG), Kafka (Strimzi), RabbitMQ, Redis
```

## 2. Parcours métier de bout en bout (2 min)

Dans le CRM (`manager@crm.local`) : créer un client, une opportunité, la passer à **GAGNÉ**.
Puis, en parallèle, la version automatisée :

```bash
MODE=k8s bash tests/e2e/scenario.sh
```

Montrer : l'e-mail dans **Mailpit**, la tâche « Kick-off client » dans **Activités**, la
notification in-app, le CA du tableau de bord.

## 3. Dapr : changer de broker sans toucher au code (1 min 30)

```bash
bash scripts/switch-broker.sh redis --k8s      # RabbitMQ -> Redis Streams
MODE=k8s bash tests/e2e/scenario.sh             # étape 11 : message trouvé dans Redis
bash scripts/switch-broker.sh rabbitmq --k8s    # retour à RabbitMQ
```

Message : seul `dapr/kubernetes/brokers/pubsub-*.yaml` change ; même image, même code.

## 4. Istio : mTLS et déploiement canary (2 min 30)

Kiali → Graph → namespace `crm` : cadenas (mTLS STRICT), trafic entre services.

```bash
bash scripts/demo-canary.sh          # 90/10 puis 50/50 puis 100 % v2 ; répartition mesurée
bash scripts/demo-canary.sh rollback # tout revient sur v1
```

Si le temps le permet : `bash scripts/demo-fault-injection.sh abort` (30 % de 503, visible
dans Grafana « Ressenti utilisateur »), puis `bash scripts/demo-fault-injection.sh stop`.
Comparaison des stratégies (rolling, canary, blue-green, shadowing) : tableau de
`docs/deploiement.md`.

## 5. Autoscaling sous charge (2 min, lancé en arrière-plan)

```bash
# terminal 3
READ_VUS=20 WRITE_VUS=5 SCALE=0.5 bash scripts/load-test.sh   # ~3 min 30
```

Pendant ce temps, Grafana « Supervision technique » → panneau Autoscaling : les réplicas
passent de 1 à 2 (HPA sur le CPU, KEDA sur le lag Kafka et la file RabbitMQ). À la fin :
résumé k6 avec les seuils verts (< 1 % d'erreurs, p95 < 800 ms).

## 6. Supervision : du monitoring à l'action (2 min)

Pendant la charge, parcourir les 4 dashboards Grafana (dossier « CRM ») :

1. **Métier** : CA gagné, pipeline ;
2. **Ressenti utilisateur** : Apdex, p95, taux d'erreurs (supervision du ressenti) ;
3. **Supervision technique** : CPU, mémoire, redémarrages, HPA (supervision technique) ;
4. **Service mesh** : trafic entre services.

Puis Explore → Tempo : une trace complète (passerelle → sales-service → Kafka →
notification, activity, analytics) ; un clic vers les logs Loki de la même requête
(`trace_id`).

```bash
bash scripts/demo-alert.sh           # coupe sales-db : alerte CRMDatabaseDown, e-mail dans Mailpit (~2 min)
bash scripts/demo-alert.sh restore
```

Message : le monitoring collecte et affiche ; la supervision **agit** (alerte, HPA,
redémarrage par la liveness probe).

## 7. GitOps avec Argo CD (2 min 30)

```bash
OVERLAY=light bash scripts/demo-gitops-local.sh          # dépôt Git dans le cluster + app of apps (~3 min)
```

Argo CD : 7 Applications `Synced` / `Healthy`.

```bash
bash scripts/demo-selfheal.sh                            # kubectl set image -> corrigé par Argo CD en quelques secondes
OVERLAY=light bash scripts/demo-gitops-local.sh change   # nouvelle version par un commit (~2 min)
OVERLAY=light bash scripts/demo-gitops-local.sh revert   # rollback par git revert (~2 min)
```

Message : Git est la seule source de vérité ; modèle **pull** (Argo CD tire) plutôt que
**push** (la CI n'a aucun accès au cluster).

## 8. Sécurité et RGPD (1 min 30)

```bash
MODE=k8s bash tests/e2e/gdpr.sh       # droit à l'oubli propagé à tous les services + audit
kubectl get networkpolicy -A           # deny all + ouvertures explicites
kubectl get sealedsecrets -A           # secrets chiffrés dans Git
```

Montrer `.github/workflows/_service.yml` : hadolint, SpotBugs, bandit, Trivy.

## 9. Conclusion (30 s)

Les cinq activités d'administration OSI (`docs/administration-osi.md`) et les limites
(`docs/rapport.md` §6) : mémoire nécessaire, cluster mono-machine, purge RGPD des
notifications in-app.

## En cas de problème

| Symptôme | Action |
|---|---|
| Pods en `CrashLoopBackOff` après une forte charge | `kubectl get pods -A \| grep -v Running` ; attendre 2 min ; sinon `kubectl -n crm rollout restart deploy` |
| API Kubernetes injoignable (mémoire saturée) | arrêter les autres conteneurs Docker ; attendre le redémarrage du plan de contrôle |
| Le canary ne revient pas à 100 % v1 | `bash scripts/demo-canary.sh rollback` |
| Pannes Istio encore actives | `bash scripts/demo-fault-injection.sh stop` |
| Port-forward fermé | relancer `bash scripts/ui.sh` |

## Lien avec le cours

Le déroulé couvre, dans l'ordre : microservices et conteneurs (1-2), Dapr et son
abstraction du broker (3), Istio et les stratégies de déploiement (4), autoscaling HPA /
KEDA (5), monitoring et supervision technique / ressenti utilisateur, trois piliers de
l'observabilité (6), GitOps pull, self-heal et rollback (7), DevSecOps et RGPD (8),
administration OSI (9).
