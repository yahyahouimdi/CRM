# Autoscaling : HPA et KEDA

Phase 6. Deux mécanismes complémentaires (ADR 0010) :

- **HPA** (natif Kubernetes, `autoscaling/v2`) pour les services synchrones dont la charge
  se voit sur le CPU : customer-service, sales-service, activity-service.
- **KEDA** 2.21.2 pour les consommateurs asynchrones dont la charge se voit **dans les
  brokers** : notification-service (profondeur des files RabbitMQ) et analytics-service
  (lag Kafka). KEDA crée lui-même un HPA (`keda-hpa-<nom>`) alimenté par ses métriques
  externes.

Les métriques CPU/mémoire viennent de **metrics-server** (installé par
`scripts/bootstrap-cluster.sh`). Sans `resources.requests`, un HPA en pourcentage ne
fonctionne pas : chaque conteneur en déclare (`deploy/base/*/deployment.yaml`).

## 1. Configuration (`deploy/autoscaling/`)

| Service | Objet | Min → max | Déclencheurs | Pourquoi |
|---|---|---|---|---|
| customer-service | HPA | 2 → 8 | CPU 70 % | API synchrone de lecture, la plus sollicitée |
| sales-service | HPA | 2 → 8 | CPU 70 % | API synchrone, écritures |
| activity-service | HPA | 2 → 8 | CPU 70 % | API + consommateur léger |
| notification-service | ScaledObject KEDA | 2 → 8 | 5 messages en attente par pod dans `notification-service-notifications.email` / `.inapp`, CPU 70 % | l'envoi d'e-mails (SMTP) est lent : la file grossit avant le CPU |
| analytics-service | ScaledObject KEDA | 2 → 3 | lag du consumer group `analytics-service` > 50, CPU 70 % | plafond = nombre de partitions Kafka (3) : un 4ᵉ consommateur resterait inactif |

Comportement (`behavior`) :

- **scale-out amorti** : fenêtre de stabilisation de 60 s, +1 pod toutes les 45 s. Une fenêtre
  à 0 provoquait un emballement : le pic CPU du démarrage d'une JVM (nouveau pod) suffisait à
  déclencher un nouveau scale-out ;
- **scale-in prudent** : fenêtre de stabilisation de 120 s, −1 pod toutes les 30 s, pour
  éviter l'effet « yo-yo » ;
- KEDA : `pollingInterval: 10` s, `cooldownPeriod: 120` s.

Le HPA ne suit que le **CPU** : la mémoire d'une JVM ne redescend pas après un pic, un
déclencheur mémoire empêcherait tout scale-in (ADR 0010).

Profil léger (`deploy/overlays/light`) : minimum 1 réplica, **maximum 2**. Sur une VM
Docker de 16 Go, monter chaque service à 3 réplicas (JVM + daprd + Envoy) saturait la mémoire
et faisait tomber le plan de contrôle kind.

Interaction avec les autres briques :

- les `PodDisruptionBudget` (`minAvailable: 1`) restent valides quel que soit le nombre de
  réplicas ;
- Argo CD ignore `spec.replicas` des Deployments (`ignoreDifferences`) : sinon il
  « corrigerait » le travail du HPA ;
- Istio répartit automatiquement le trafic sur les nouveaux pods (endpoints du Service).

## 2. Test de charge k6 (`tests/load/crm-load.js`)

```bash
bash scripts/load-test.sh              # ~7 min, k6 dans un conteneur grafana/k6:2.4.0
SCALE=0.5 bash scripts/load-test.sh    # version courte (~3 min 30)
# dans un autre terminal :
kubectl get hpa -n crm -w
kubectl get scaledobject -n crm
```

| Scénario | Utilisateurs virtuels | Parcours |
|---|---|---|
| `lecture` | 0 → 40 | connexion, liste des clients, recherche, fiche client, pipeline, tableau de bord |
| `ventes` | 0 → 10 | création de client, d'opportunité, avancement des étapes jusqu'à GAGNÉ (déclenche e-mails, tâches, événements Kafka) |

Profil : échauffement 1 min (1/3 de la charge), montée 2 min, plateau 3 min, descente 1 min.

Seuils (le test échoue s'ils ne sont pas tenus) : moins de 1 % d'erreurs HTTP, p95 de
lecture < 800 ms, plus de 99 % de vérifications réussies.

Ce que l'on doit observer :

1. `kubectl get hpa -n crm -w` : les cibles CPU dépassent 70 %, `REPLICAS` passe de 2 à 4,
   6... (scale-out) ;
2. `keda-hpa-notification-service` augmente quand la file e-mail dépasse 5 messages par pod ;
3. après la fin du test et 2 min de stabilisation, retour progressif à 2 réplicas
   (scale-in) ;
4. Grafana « CRM · Supervision technique » → panneau « Autoscaling : réplicas actuels /
   souhaités » ; « Ressenti utilisateur » → la latence p95 remonte puis redescend quand
   les nouveaux pods sont prêts.

## 3. Résultats mesurés (profil léger, VM Docker 16 Go / 16 vCPU, 2026-12-23)

Le test a d'abord **échoué**, et ce sont ces échecs qui ont révélé de vrais défauts :

| Essai | Requêtes/s | Erreurs | p95 lecture | Cause identifiée → correction |
|---|---|---|---|---|
| 1 (40+10 VU, max 3 réplicas) | 25 | 1,8 % | 7,9 s | sonde liveness Python synchrone, bloquée derrière le pool de threads saturé → redémarrages en boucle. **Correction** : `/health/live` en `async` |
| 2 (idem) | 42 | 6,2 % | 2,2 s | pression mémoire (PSI `full` 34 %), 503 `UH` (plus aucun pod prêt), plan de contrôle kind en panne. **Correction** : profil léger plafonné à 2 réplicas |
| 3 (20+5 VU) | 26 | 0,8 % | 2,1 s | gestionnaires d'événements `async` exécutant du code synchrone (SQL, Dapr, SMTP) : chaque événement figeait la boucle uvicorn. **Correction** : `run_in_threadpool` |
| 4 (idem) | 39 | 0,01 % | 2,05 s | services Python bridés à 0,5 CPU (throttling 70 à 98 %). **Correction** : limite à 1 CPU (1 processus uvicorn = 1 cœur au plus) |
| 5 (idem) | **62** | **0 %** | **535 ms** ✓ | `GET /activities` ignorait `size` et renvoyait toute la table (2 934 lignes) ; cache du tableau de bord recalculé N fois en parallèle après chaque invalidation. **Corrections** : pagination SQL, « single flight » |
| 6 (40+10 VU) | 67 | 0,18 % | 1,9 s | saturation attendue : tous les services à leur plafond de 2 réplicas |

Lecture : avec `READ_VUS=20 WRITE_VUS=5`, tous les seuils sont tenus ; les autoscalers
passent de 1 à 2 réplicas en ~1 min 30 de montée en charge et reviennent à 1 environ 2 min
après la fin (fenêtre de stabilisation). Le profil complet (40+10) dépasse la capacité du
profil léger plafonné à 2 : il faut le profil `dev` (max 8) et plus de mémoire (WSL
`memory=24GB` dans `%UserProfile%\.wslconfig`).

```bash
READ_VUS=20 WRITE_VUS=5 SCALE=0.5 bash scripts/load-test.sh   # profil léger : seuils verts
```

## 4. Captures d'écran à prendre

1. Terminal `kubectl get hpa -n crm -w` pendant le plateau (réplicas > 2).
2. Résumé k6 (seuils verts).
3. Panneau Grafana Autoscaling montrant la montée puis la descente.

## Lien avec le cours

- **Élasticité / scalabilité horizontale** : ajout et retrait automatiques de pods selon la
  charge réelle, sans intervention humaine.
- **Kubernetes** : HPA `autoscaling/v2` (ressources), metrics-server, requests/limits,
  PodDisruptionBudget.
- **Pilotage par les événements** : KEDA dimensionne selon la file RabbitMQ et le lag Kafka,
  une mesure plus juste que le CPU pour un consommateur asynchrone.
- **Supervision** : l'autoscaling est l'« action automatique » associée aux alertes de
  charge (voir `docs/supervision.md`).
