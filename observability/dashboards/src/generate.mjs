// Génère les 4 tableaux de bord Grafana du CRM (« dashboards as code »).
//   node observability/dashboards/src/generate.mjs
// Les JSON produits sont versionnés et provisionnés automatiquement par le sidecar Grafana
// (ConfigMaps générés par observability/dashboards/kustomization.yaml).
import { writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const OUT = join(dirname(fileURLToPath(import.meta.url)), "..");
const PROM = { type: "prometheus", uid: "prometheus" };
const BLUE = "#257de0"; // couleur unique des séries simples (identique au frontend)

let nextId = 1;
const grid = { x: 0, y: 0, rowH: 0 };
function place(w, h) {
  if (grid.x + w > 24) { grid.x = 0; grid.y += grid.rowH; grid.rowH = 0; }
  const pos = { x: grid.x, y: grid.y, w, h };
  grid.x += w; grid.rowH = Math.max(grid.rowH, h);
  return pos;
}
function row(title) {
  if (grid.x !== 0) { grid.y += grid.rowH; grid.x = 0; grid.rowH = 0; }
  const p = { type: "row", id: nextId++, title, collapsed: false, gridPos: { x: 0, y: grid.y, w: 24, h: 1 }, panels: [] };
  grid.y += 1;
  return p;
}
const target = (expr, legend = "", extra = {}) => ({ datasource: PROM, expr, legendFormat: legend, refId: String.fromCharCode(65 + (extra.i || 0)), ...extra.t });
const targets = (list) => list.map(([e, l], i) => target(e, l, { i }));

function stat(title, expr, { unit = "short", w = 4, h = 4, thresholds, decimals, desc, color = "thresholds" } = {}) {
  return {
    type: "stat", id: nextId++, title, description: desc, datasource: PROM, gridPos: place(w, h),
    targets: targets([[expr, ""]]),
    options: { reduceOptions: { calcs: ["lastNotNull"] }, colorMode: "value", graphMode: "area", textMode: "value" },
    fieldConfig: { defaults: { unit, decimals, color: { mode: color, fixedColor: BLUE },
      thresholds: thresholds || { mode: "absolute", steps: [{ color: BLUE, value: null }] } }, overrides: [] },
  };
}
function ts(title, series, { unit = "short", w = 12, h = 8, stack = false, desc, min, single = false } = {}) {
  return {
    type: "timeseries", id: nextId++, title, description: desc, datasource: PROM, gridPos: place(w, h),
    targets: targets(series),
    options: { legend: { displayMode: "list", placement: "bottom", showLegend: series.length > 1 || !single }, tooltip: { mode: "multi", sort: "desc" } },
    fieldConfig: {
      defaults: { unit, min, color: single ? { mode: "fixed", fixedColor: BLUE } : { mode: "palette-classic" },
        custom: { lineWidth: 2, fillOpacity: stack ? 30 : 8, stacking: { mode: stack ? "normal" : "none" }, showPoints: "never" } },
      overrides: [],
    },
  };
}
function bars(title, expr, legend, { unit = "short", w = 12, h = 8, desc } = {}) {
  return {
    type: "bargauge", id: nextId++, title, description: desc, datasource: PROM, gridPos: place(w, h),
    targets: [target(expr, legend, { t: { instant: true } })],
    options: { orientation: "horizontal", displayMode: "basic", showUnfilled: true, valueMode: "text", namePlacement: "left",
      reduceOptions: { calcs: ["lastNotNull"] } },
    fieldConfig: { defaults: { unit, color: { mode: "fixed", fixedColor: BLUE }, min: 0 }, overrides: [] },
  };
}
function table(title, expr, columns, { w = 12, h = 8, desc, unit } = {}) {
  return {
    type: "table", id: nextId++, title, description: desc, datasource: PROM, gridPos: place(w, h),
    targets: [target(expr, "", { t: { instant: true, format: "table" } })],
    transformations: [{ id: "organize", options: { excludeByName: { Time: true }, renameByName: columns } }],
    fieldConfig: { defaults: { unit }, overrides: [] },
    options: { showHeader: true, sortBy: [{ displayName: "Valeur", desc: true }] },
  };
}

function dashboard(uid, title, description, tags, build, templating = []) {
  nextId = 1; grid.x = 0; grid.y = 0; grid.rowH = 0;
  const panels = build();
  return {
    uid, title, description, tags: ["crm", ...tags], editable: true, schemaVersion: 39, version: 1,
    time: { from: "now-1h", to: "now" }, refresh: "30s", timezone: "browser", graphTooltip: 1,
    templating: { list: templating }, annotations: { list: [] }, links: [
      { title: "Tableaux de bord CRM", type: "dashboards", tags: ["crm"], asDropdown: true },
    ],
    panels,
  };
}
const nsVar = {
  name: "namespace", label: "Namespace", type: "custom", query: "crm,crm-data", current: { text: "crm", value: "crm" },
  options: [{ text: "crm", value: "crm", selected: true }, { text: "crm-data", value: "crm-data", selected: false }],
};
const pct = { mode: "absolute", steps: [{ color: "red", value: null }, { color: "orange", value: 0.995 }, { color: "green", value: 0.999 }] };

// 1 ---------------------------------------------------------------- supervision technique
const technique = dashboard("crm-technique", "CRM · Supervision technique (exploitants)",
  "Santé de l'infrastructure : nœuds, pods, ressources, autoscaling et couche données.", ["technique"], () => [
    row("Cluster"),
    stat("Nœuds prêts", 'sum(kube_node_status_condition{condition="Ready",status="true"})', { w: 4 }),
    stat("Pods en cours d'exécution (crm)", 'sum(kube_pod_status_phase{namespace="crm",phase="Running"})', { w: 4 }),
    stat("Pods non prêts", 'sum(kube_pod_status_ready{namespace=~"crm|crm-data",condition="false"}) or vector(0)',
      { w: 4, thresholds: { mode: "absolute", steps: [{ color: "green", value: null }, { color: "red", value: 1 }] } }),
    stat("Redémarrages (1 h)", 'sum(increase(kube_pod_container_status_restarts_total{namespace=~"crm|crm-data"}[1h])) or vector(0)',
      { w: 4, decimals: 0, thresholds: { mode: "absolute", steps: [{ color: "green", value: null }, { color: "orange", value: 1 }, { color: "red", value: 5 }] } }),
    stat("Alertes actives", 'sum(ALERTS{alertstate="firing",alertname=~"CRM.*"}) or vector(0)',
      { w: 4, thresholds: { mode: "absolute", steps: [{ color: "green", value: null }, { color: "red", value: 1 }] } }),
    stat("CPU du cluster", '1 - avg(rate(node_cpu_seconds_total{mode="idle"}[5m]))', { w: 4, unit: "percentunit" }),
    ts("CPU par nœud", [['1 - avg by (instance) (rate(node_cpu_seconds_total{mode="idle"}[5m]))', "{{instance}}"]], { unit: "percentunit", min: 0 }),
    ts("Mémoire utilisée par nœud", [['1 - node_memory_MemAvailable_bytes / node_memory_MemTotal_bytes', "{{instance}}"]], { unit: "percentunit", min: 0 }),
    row("Pods ($namespace)"),
    ts("CPU par pod", [['sum by (pod) (rate(container_cpu_usage_seconds_total{namespace="$namespace",container!=""}[5m]))', "{{pod}}"]], { unit: "cores" }),
    ts("Mémoire par pod", [['sum by (pod) (container_memory_working_set_bytes{namespace="$namespace",container!=""})', "{{pod}}"]], { unit: "bytes" }),
    table("Redémarrages par conteneur (24 h)", 'sort_desc(sum by (pod, container) (increase(kube_pod_container_status_restarts_total{namespace="$namespace"}[24h])) > 0)',
      { pod: "Pod", container: "Conteneur", Value: "Valeur" }, { w: 12 }),
    ts("Autoscaling : réplicas actuels / souhaités (HPA)", [
      ['kube_horizontalpodautoscaler_status_current_replicas{namespace="crm"}', "{{horizontalpodautoscaler}} actuel"],
      ['kube_horizontalpodautoscaler_status_desired_replicas{namespace="crm"}', "{{horizontalpodautoscaler}} souhaité"],
    ], { w: 12, desc: "Montée en charge (scale-out) puis retour au minimum (scale-in) pendant le test k6." }),
    row("Données"),
    stat("PostgreSQL disponibles (/5)", 'count(cnpg_collector_up == 1) or vector(0)', { w: 4,
      thresholds: { mode: "absolute", steps: [{ color: "red", value: null }, { color: "green", value: 5 }] } }),
    ts("Connexions PostgreSQL par base", [['sum by (cluster) (cnpg_backends_total)', "{{cluster}}"]], { w: 10 }),
    ts("Taille des bases", [['max by (cluster) (cnpg_pg_database_size_bytes{datname=~".*_db"})', "{{cluster}}"]], { w: 10, unit: "bytes" }),
    ts("Kafka : lag des consumer groups", [['crm:kafka_consumergroup_lag:sum', "{{consumergroup}} / {{topic}}"]], { w: 12,
      desc: "Messages en attente de traitement. KEDA scale analytics-service sur cette valeur." }),
    ts("RabbitMQ : messages en file", [['sum by (queue) (rabbitmq_detailed_queue_messages_ready)', "{{queue}}"]], { w: 12,
      desc: "Commandes de notification en attente. KEDA scale notification-service sur cette valeur." }),
    ts("Redis : mémoire utilisée", [['redis_memory_used_bytes', "redis"]], { w: 12, unit: "bytes", single: true }),
    ts("Redis : clients connectés", [['redis_connected_clients', "clients"]], { w: 12, single: true }),
  ], [nsVar]);

// 2 ---------------------------------------------------------------- ressenti utilisateur
const GW = 'reporter="source",source_workload="istio-ingressgateway"';
const user = dashboard("crm-ressenti-utilisateur", "CRM · Ressenti utilisateur (responsables fonctionnels)",
  "Ce que vivent les utilisateurs : disponibilité (SLO 99,5 %), temps de réponse, erreurs, Apdex. Source : métriques Istio de l'Ingress Gateway.",
  ["utilisateur", "slo"], () => [
    row("Engagements de service"),
    stat("Disponibilité (30 j) · SLO 99,5 %", `1 - (sum(rate(istio_requests_total{${GW},response_code=~"5.."}[30d])) or vector(0)) / sum(rate(istio_requests_total{${GW}}[30d]))`,
      { w: 6, unit: "percentunit", decimals: 3, thresholds: pct }),
    stat("Budget d'erreur restant", `1 - ((sum(rate(istio_requests_total{${GW},response_code=~"5.."}[30d])) or vector(0)) / sum(rate(istio_requests_total{${GW}}[30d]))) / 0.005`,
      { w: 6, unit: "percentunit", desc: "Part des 0,5 % d'erreurs autorisées par le SLO qui n'a pas encore été consommée.",
        thresholds: { mode: "absolute", steps: [{ color: "red", value: null }, { color: "orange", value: 0.25 }, { color: "green", value: 0.5 }] } }),
    stat("Apdex (T = 250 ms)", "crm:apdex:5m", { w: 6, decimals: 2,
      thresholds: { mode: "absolute", steps: [{ color: "red", value: null }, { color: "orange", value: 0.85 }, { color: "green", value: 0.94 }] } }),
    stat("Taux d'erreurs 5xx (5 min)", `(sum(rate(istio_requests_total{${GW},response_code=~"5.."}[5m])) or vector(0)) / sum(rate(istio_requests_total{${GW}}[5m]))`,
      { w: 6, unit: "percentunit", thresholds: { mode: "absolute", steps: [{ color: "green", value: null }, { color: "orange", value: 0.01 }, { color: "red", value: 0.05 }] } }),
    row("Temps de réponse"),
    ts("Latence de bout en bout p50 / p95 / p99 (Gateway)", [
      [`histogram_quantile(0.50, sum by (le) (rate(istio_request_duration_milliseconds_bucket{${GW}}[5m])))`, "p50"],
      [`histogram_quantile(0.95, sum by (le) (rate(istio_request_duration_milliseconds_bucket{${GW}}[5m])))`, "p95"],
      [`histogram_quantile(0.99, sum by (le) (rate(istio_request_duration_milliseconds_bucket{${GW}}[5m])))`, "p99"],
    ], { unit: "ms", w: 12 }),
    ts("Latence p95 par service", [["crm:request_duration_ms:p95_5m", "{{destination_workload}}"]], { unit: "ms", w: 12 }),
    table("Endpoints les plus lents (p95, Spring Boot)", 'topk(10, histogram_quantile(0.95, sum by (app, method, uri, le) (rate(http_server_requests_seconds_bucket{uri!~"/actuator.*"}[15m]))))',
      { app: "Service", method: "Méthode", uri: "Endpoint", Value: "Valeur" }, { w: 12, unit: "s" }),
    table("Endpoints les plus lents (p95, FastAPI)", 'topk(10, histogram_quantile(0.95, sum by (app, method, handler, le) (rate(http_request_duration_seconds_bucket{handler!~"/metrics|/health.*"}[15m]))))',
      { app: "Service", method: "Méthode", handler: "Endpoint", Value: "Valeur" }, { w: 12, unit: "s" }),
    row("Erreurs et trafic"),
    ts("Requêtes par seconde par service", [["crm:requests:rate5m", "{{destination_workload}}"]], { unit: "reqps", w: 12 }),
    ts("Taux de 5xx par service", [["crm:requests_5xx:ratio5m", "{{destination_workload}}"]], { unit: "percentunit", w: 12 }),
  ]);

// 3 ---------------------------------------------------------------- service mesh
const D = 'reporter="destination",destination_workload_namespace="crm"';
const mesh = dashboard("crm-service-mesh", "CRM · Service mesh (Istio)",
  "Trafic entre services, chiffrement mTLS, répartition canary et protections (retries, circuit breaker).", ["istio", "mesh"], () => [
    row("Sécurité du mesh"),
    stat("Trafic chiffré mTLS", `sum(rate(istio_requests_total{${D},connection_security_policy="mutual_tls"}[5m])) / sum(rate(istio_requests_total{${D}}[5m]))`,
      { w: 6, unit: "percentunit", thresholds: { mode: "absolute", steps: [{ color: "red", value: null }, { color: "green", value: 0.99 }] } }),
    stat("Requêtes refusées (403, AuthorizationPolicy)", `sum(rate(istio_requests_total{${D},response_code="403"}[5m])) * 60 or vector(0)`,
      { w: 6, unit: "short", desc: "Requêtes par minute rejetées par les politiques d'autorisation Istio." }),
    stat("JWT rejetés (401)", `sum(rate(istio_requests_total{${D},response_code="401"}[5m])) * 60 or vector(0)`, { w: 6 }),
    stat("Pods éjectés (circuit breaker)", 'sum(envoy_cluster_outlier_detection_ejections_active) or vector(0)', { w: 6 }),
    row("Trafic"),
    table("Flux entre services (req/s)", `sum by (source_workload, destination_workload) (rate(istio_requests_total{${D}}[5m])) > 0`,
      { source_workload: "Source", destination_workload: "Destination", Value: "Valeur" }, { w: 12, unit: "reqps" }),
    ts("Répartition canary customer-service (par version)", [
      [`sum by (destination_version) (rate(istio_requests_total{${D},destination_workload=~"customer-service.*"}[1m]))`, "{{destination_version}}"],
    ], { w: 12, unit: "reqps", stack: true, desc: "90/10 puis 50/50 puis 100 % pendant scripts/demo-canary.sh." }),
    ts("Trafic par version (tous services)", [[`sum by (destination_app, destination_version) (rate(istio_requests_total{${D}}[1m]))`, "{{destination_app}} {{destination_version}}"]], { w: 12, unit: "reqps" }),
    ts("Retries Envoy", [['sum by (cluster_name) (rate(envoy_cluster_upstream_rq_retry{cluster_name=~"outbound.*crm.*"}[5m]))', "{{cluster_name}}"]], { w: 12, unit: "reqps" }),
    ts("Octets échangés (TCP) vers la couche données", [[`sum by (destination_service_name) (rate(istio_tcp_sent_bytes_total{reporter="source",source_workload_namespace="crm"}[5m]))`, "{{destination_service_name}}"]], { w: 24, unit: "Bps" }),
  ]);

// 4 ---------------------------------------------------------------- métier
const metier = dashboard("crm-metier", "CRM · Métier",
  "Indicateurs commerciaux : chiffre d'affaires gagné, pipeline par étape, conversions et activité.", ["metier"], () => [
    row("Résultats"),
    stat("Chiffre d'affaires gagné (TND)", "max(crm_won_revenue)", { w: 6, unit: "none", decimals: 0, color: "fixed" }),
    stat("Taux de conversion", "max(crm_conversion_rate)", { w: 6, unit: "percentunit", color: "fixed" }),
    stat("Clients", "max(crm_customers)", { w: 6, color: "fixed" }),
    stat("Leads", "max(crm_leads)", { w: 6, color: "fixed" }),
    row("Pipeline"),
    bars("Opportunités par étape", 'max by (stage) (crm_pipeline_opportunities)', "{{stage}}", { w: 12 }),
    bars("Montant par étape (TND)", 'max by (stage) (crm_pipeline_amount)', "{{stage}}", { w: 12, unit: "none" }),
    row("Activité"),
    ts("Opportunités gagnées (par heure)", [["sum(increase(crm_opportunities_won_total[1h]))", "gagnées"]], { w: 8, single: true }),
    ts("Clients créés (par heure)", [["sum(increase(crm_customer_creations_total[1h]))", "créés"]], { w: 8, single: true }),
    ts("Montant moyen d'une affaire gagnée (TND)", [['sum(rate(crm_opportunity_amount_sum{outcome="won"}[1h])) / sum(rate(crm_opportunity_amount_count{outcome="won"}[1h]))', "moyenne"]], { w: 8, single: true }),
    ts("Notifications envoyées", [["sum by (channel) (rate(crm_notifications_sent_total[5m])) * 60", "{{channel}}"]], { w: 12, unit: "short", desc: "Par minute, par canal (e-mail, in-app)." }),
    ts("Connexions", [["sum by (result) (rate(crm_auth_logins_total[5m])) * 60", "{{result}}"]], { w: 12, desc: "Par minute : succès / échecs." }),
  ]);

for (const [file, d] of [["technique", technique], ["ressenti-utilisateur", user], ["service-mesh", mesh], ["metier", metier]]) {
  writeFileSync(join(OUT, `${file}.json`), JSON.stringify(d, null, 2) + "\n");
  console.log(`${file}.json : ${d.panels.length} panneaux`);
}
