# Observabilité, monitoring et supervision

Phase 5. Pile installée par `bash scripts/install-platform.sh observability` dans le
namespace `observability` :

| Brique | Version | Rôle |
|---|---|---|
| kube-prometheus-stack | chart 96.9.4 | Prometheus, Alertmanager, Grafana, node-exporter, kube-state-metrics, Prometheus Operator |
| Loki | chart 7.7.0 (SingleBinary) | stockage des logs JSON |
| Grafana Alloy | chart 1.17.0 | collecte des logs des pods → Loki (un seul collecteur, via l'API Kubernetes) |
| Tempo | chart 1.24.4 (Tempo 2.10.11) | traces distribuées (OTLP) |
| Kiali | chart 2.36.1 | graphe du maillage Istio, état du mTLS |

Profil léger (`LIGHT=1`) : Loki, Alloy et Tempo ne sont pas installés, rétention et
ressources de Prometheus réduites (`observability/values/kube-prometheus-stack-light.yaml`).

Accès : `make ui` (ou `bash scripts/ui.sh`) → Grafana http://localhost:3001, Prometheus
:9091, Alertmanager :9093, Kiali :20001.

## 1. Les trois piliers

| Pilier | Source | Transport | Stockage | Où regarder |
|---|---|---|---|---|
| **Métriques** | Actuator/Micrometer (Java), `prometheus_client` (Python), Envoy (Istio), `daprd`, exporters (CNPG, Kafka, RabbitMQ, Redis), kube-state-metrics, node-exporter | pull Prometheus via `ServiceMonitor` / `PodMonitor` | Prometheus (TSDB) | Grafana, 4 dashboards |
| **Logs** | stdout des conteneurs, JSON avec `trace_id` et données personnelles masquées | Alloy (`loki.source.kubernetes`) | Loki | Grafana → Explore → Loki : `{namespace="crm"} \| json \| level="ERROR"` |
| **Traces** | Envoy (Istio, fournisseur `otel-tempo`), `daprd` (config `crm-config`) | OTLP gRPC 4317 | Tempo | Grafana → Explore → Tempo ; lien log ↔ trace par `trace_id` |

Le `traceparent` W3C entrant est conservé dans la table `outbox` puis renvoyé à Dapr lors
de la publication (ADR 0012) : une trace relie la requête HTTP de l'utilisateur, l'écriture
en base, le passage par Kafka et le traitement par les consommateurs.

## 2. Collecte : ServiceMonitors et PodMonitors (`observability/monitors/`)

| Fichier | Cibles |
|---|---|
| `istio.yaml` | `envoy-stats` (PodMonitor sur tous les sidecars, port 15020 avec fusion des métriques applicatives), istiod |
| `dapr.yaml` | sidecars `daprd` (port 9090, exclu de la capture Envoy) et plan de contrôle Dapr |
| `data.yaml` | CloudNativePG (port 9187 de chaque instance), Kafka Exporter (Strimzi), RabbitMQ (plugin Prometheus 15692), redis_exporter |

Les applications sont collectées **à travers Istio** : la fusion des métriques
(`prometheus.io/*` + port 15020) évite d'ouvrir un port en clair hors du mTLS STRICT.

### Métriques métier exposées

| Métrique | Service | Signification |
|---|---|---|
| `crm_customer_creations_total` | customer-service | clients créés |
| `crm_opportunities_won_total`, `crm_opportunity_amount_sum` / `_count` | sales-service | affaires gagnées, montant (distribution) |
| `crm_auth_logins_total{result}` | auth-service | connexions réussies / échouées |
| `crm_notifications_sent_total{channel,template}` | notification-service | e-mails et notifications in-app |
| `crm_analytics_events_processed_total{topic}`, `crm_analytics_cache_lookups_total{result}` | analytics-service | événements intégrés, efficacité du cache Redis |
| `crm_pipeline_opportunities{stage}`, `crm_pipeline_amount{stage}`, `crm_won_revenue`, `crm_conversion_rate`, `crm_customers`, `crm_leads` | analytics-service | état du pipeline (collecteur calculé à chaque collecte) |

## 3. Les 4 dashboards (versionnés dans `observability/dashboards/`)

Générés par `node observability/dashboards/src/generate.mjs` (JSON reproductible), montés
dans Grafana par le sidecar (ConfigMaps `grafana_dashboard=1`, dossier « CRM »).

| Dashboard | Public | Panneaux principaux |
|---|---|---|
| **CRM · Supervision technique** | exploitants | nœuds prêts, pods non prêts, redémarrages, alertes actives ; CPU/mémoire par nœud et par pod ; réplicas HPA ; PostgreSQL disponibles (/5), connexions, taille des bases ; lag Kafka ; messages RabbitMQ ; Redis |
| **CRM · Ressenti utilisateur** | responsables fonctionnels | disponibilité 30 j vs SLO 99,5 %, budget d'erreur restant, **Apdex** (T = 250 ms), taux de 5xx, latence p50/p95/p99 à la Gateway, latence p95 par service, endpoints les plus lents |
| **CRM · Service mesh (Istio)** | exploitants réseau | part du trafic mTLS, 403 (AuthorizationPolicy), 401 (JWT), pods éjectés (circuit breaker), flux entre services, **répartition canary**, retries Envoy, octets vers la couche données |
| **CRM · Métier** | direction commerciale | CA gagné, taux de conversion, clients, leads, opportunités et montants par étape, affaires gagnées par heure, montant moyen, notifications, connexions |

## 4. Règles et alertes (`observability/rules/crm-rules.yaml`)

### Règles d'enregistrement

`crm:requests:rate5m`, `crm:requests_5xx:ratio5m`, `crm:request_duration_ms:p95_5m`,
`crm:apdex:5m` et `crm:kafka_consumergroup_lag:sum` : calculées une fois, réutilisées par
les dashboards et les alertes.

### Monitoring 1.0 : seuils fixes

| Alerte | Condition | Sévérité | Action automatique | Action humaine |
|---|---|---|---|---|
| CRMHighCPU | CPU > 90 % de la limite, 5 min | warning | le HPA ajoute des réplicas | vérifier la cause de la charge |
| CRMHigh5xxRate | > 5 % de 5xx, 2 min | critical | retries Istio, éjection des pods fautifs | rollback (`rollout undo` / `git revert`) |
| CRMPodCrashLooping | CrashLoopBackOff, 1 min | critical | liveness probe | `kubectl logs --previous` |
| CRMServiceUnavailable | 0 réplica disponible, 1 min | critical | readiness : retrait du trafic | vérifier la base, les logs |
| CRMDatabaseDown | `cnpg_collector_up` absent ou à 0, 1 min | critical | CloudNativePG recrée l'instance | `kubectl cnpg status` |
| CRMKafkaConsumerLagHigh | lag > 100, 5 min | warning | KEDA augmente analytics-service | erreurs du consommateur |
| CRMRabbitQueueGrowing | > 100 messages et dérivée positive | warning | KEDA augmente notification-service | serveur SMTP |
| CRMLoginFailuresSpike | > 10 échecs de connexion / min | warning | – | analyser, bloquer à la Gateway |

### Monitoring 2.0 : prédictif et relatif à la normale

| Alerte | Principe | Expression clé |
|---|---|---|
| CRMVolumeFillingUpIn24h | extrapolation du remplissage d'un PVC | `predict_linear(kubelet_volume_stats_available_bytes[6h], 24*3600) < 0` |
| CRMKafkaLagWillExplode | tendance du lag sur 30 min projetée à 1 h | `predict_linear(crm:kafka_consumergroup_lag:sum[30m], 3600) > 1000` |
| CRMLatencyAboveHourlyNormal | écart à la moyenne de l'heure passée, pas un seuil absolu | p95 > 1,5 × `avg_over_time(p95[1h])` |
| CRMApdexDegraded | satisfaction utilisateur plutôt que métrique technique | `crm:apdex:5m < 0.85` |

### Routage Alertmanager

- `equipe-exploitation` (récepteur par défaut) : e-mail via Mailpit (SMTP interne).
- `equipe-metier` : alertes portant `team: metier` (ressenti utilisateur).
- Inhibition : une alerte `critical` masque les `warning` du même service (pas de tempête
  d'alertes) ; `Watchdog` est envoyé vers `null`.

## 5. Monitoring vs supervision appliqués au projet

| | Monitoring (collecter, mesurer) | Supervision (interpréter, décider, agir) |
|---|---|---|
| Question | « Quelle est la valeur ? » | « Est-ce normal ? Que faut-il faire ? » |
| Exemple CRM | `kafka_consumergroup_lag` = 340 | le lag croît depuis 30 min → il dépassera 1000 dans 1 h → KEDA ajoute des consommateurs, sinon alerte |
| Outils | Prometheus, exporters, Loki, Tempo | règles PrometheusRule, Alertmanager, HPA/KEDA, probes, CloudNativePG |
| Sortie | séries temporelles, logs, traces | alertes routées, actions automatiques, décisions humaines (`action`) |

| Donnée | Alerte | Action automatique | Action humaine |
|---|---|---|---|
| CPU des pods | CRMHighCPU | HPA scale-out | dimensionnement |
| Profondeur des files RabbitMQ | CRMRabbitQueueGrowing | KEDA scale-out de notification-service | SMTP |
| Lag Kafka | CRMKafkaConsumerLagHigh / WillExplode | KEDA scale-out d'analytics-service | partitions |
| Disponibilité PostgreSQL | CRMDatabaseDown | CloudNativePG (recréation, bascule) | restauration |
| Taux de 5xx | CRMHigh5xxRate | retries + outlier detection Istio | rollback |
| Probes | CRMPodCrashLooping / ServiceUnavailable | redémarrage, retrait du trafic | diagnostic |
| Apdex, latence relative | CRMApdexDegraded / LatencyAboveHourlyNormal | – | analyse des traces |

## 6. Démos

```bash
bash scripts/demo-alert.sh            # coupe sales-db -> CRMDatabaseDown firing -> e-mail dans Mailpit
bash scripts/demo-alert.sh restore
bash scripts/demo-fault-injection.sh abort   # 30 % de 503 -> CRMHigh5xxRate, Apdex en baisse
bash scripts/demo-fault-injection.sh stop
```

Trace complète : lancer `MODE=k8s bash tests/e2e/scenario.sh`, puis Grafana → Explore →
Tempo → recherche `service.name = istio-ingressgateway` ; la trace de
`PATCH /api/v1/opportunities/{id}/stage` montre Gateway → sales-service → PostgreSQL →
publication Dapr → Kafka → activity-service / notification-service / analytics-service.

## 7. Captures d'écran à prendre

1. Les 4 dashboards pendant le test de charge.
2. Alertmanager avec CRMDatabaseDown en firing, et l'e-mail dans Mailpit.
3. Une trace Tempo de bout en bout (span Kafka inclus).
4. Loki : logs JSON avec `trace_id` et e-mail masqué (`***@***`).
5. Kiali : graphe avec cadenas mTLS.

## Lien avec le cours

- **Monitoring vs supervision** : collecte (Prometheus, Loki, Tempo) d'un côté,
  interprétation et action (règles, Alertmanager, HPA/KEDA, opérateurs) de l'autre ;
  tableau donnée → alerte → action ci-dessus.
- **Monitoring 1.0 / 2.0** : seuils fixes contre alertes prédictives (`predict_linear`),
  relatives à la normale (moyenne horaire) et centrées utilisateur (Apdex, budget d'erreur).
- **Prometheus / Grafana** : modèle pull, exporters, PromQL, règles d'enregistrement,
  dashboards par public (exploitant, utilisateur, mesh, métier).
- **Administration OSI** : gestion des performances et des pannes (voir
  `docs/administration-osi.md`).
