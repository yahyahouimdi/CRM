// Test de charge k6 du CRM (phase 6) : montée en charge progressive, plateau, puis descente.
// Objectif : voir le HPA / KEDA ajouter des pods (scale-out) puis les retirer (scale-in).
//
//   make load-test                       # via Docker (image grafana/k6:2.4.0)
//   BASE_URL=http://localhost:9080 CRM_DEMO_PASSWORD=... k6 run tests/load/crm-load.js
//
// Deux scénarios en parallèle :
//   - « lecture » : consultation des clients, opportunités, tableau de bord (CPU des services)
//   - « ventes »  : création client + opportunité menée jusqu'à GAGNÉ -> événements Kafka
//                   (lag d'analytics-service) et commandes RabbitMQ (files de notification-service)
import http from "k6/http";
import { check, group, sleep } from "k6";
import { Trend } from "k6/metrics";

const BASE = __ENV.BASE_URL || "http://host.docker.internal:9080";
const PASSWORD = __ENV.CRM_DEMO_PASSWORD;
const DURATION_SCALE = Number(__ENV.SCALE || 1); // 0.5 = test deux fois plus court
const wonLatency = new Trend("crm_opportunity_won_ms", true);

const stages = (peak) => [
  { duration: `${60 * DURATION_SCALE}s`, target: Math.ceil(peak / 3) }, // échauffement
  { duration: `${120 * DURATION_SCALE}s`, target: peak },               // montée -> scale-out
  { duration: `${180 * DURATION_SCALE}s`, target: peak },               // plateau
  { duration: `${60 * DURATION_SCALE}s`, target: 0 },                   // descente -> scale-in
];

export const options = {
  scenarios: {
    lecture: { executor: "ramping-vus", exec: "browse", startVUs: 0, stages: stages(Number(__ENV.READ_VUS || 40)) },
    ventes: { executor: "ramping-vus", exec: "sell", startVUs: 0, stages: stages(Number(__ENV.WRITE_VUS || 10)) },
  },
  thresholds: {
    http_req_failed: ["rate<0.01"],                 // moins de 1 % d'erreurs
    "http_req_duration{scenario:lecture}": ["p(95)<800"],
    checks: ["rate>0.99"],
  },
};

export function setup() {
  if (!PASSWORD) throw new Error("CRM_DEMO_PASSWORD manquant");
  const tokens = {};
  for (const email of ["manager@crm.local", "commercial1@crm.local", "commercial2@crm.local"]) {
    const r = http.post(`${BASE}/api/v1/auth/login`, JSON.stringify({ email, password: PASSWORD }),
      { headers: { "Content-Type": "application/json" } });
    check(r, { "connexion OK": (x) => x.status === 200 });
    tokens[email] = r.json("accessToken");
  }
  return tokens;
}

const params = (token) => ({ headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" } });

export function browse(tokens) {
  const p = params(tokens["manager@crm.local"]);
  group("consultation", () => {
    check(http.get(`${BASE}/api/v1/customers?size=20`, p), { "clients 200": (r) => r.status === 200 });
    check(http.get(`${BASE}/api/v1/opportunities?size=20`, p), { "opportunités 200": (r) => r.status === 200 });
    check(http.get(`${BASE}/api/v1/analytics/dashboard`, p), { "dashboard 200": (r) => r.status === 200 });
    check(http.get(`${BASE}/api/v1/activities?size=20`, p), { "activités 200": (r) => r.status === 200 });
  });
  sleep(0.5);
}

export function sell(tokens) {
  const p = params(tokens[`commercial${1 + (__VU % 2)}@crm.local`]);
  group("vente complète", () => {
    const c = http.post(`${BASE}/api/v1/customers`, JSON.stringify({ name: `Charge ${__VU}-${__ITER}`, city: "Tunis" }), p);
    if (!check(c, { "client créé": (r) => r.status === 201 })) return;
    const o = http.post(`${BASE}/api/v1/opportunities`,
      JSON.stringify({ customerId: c.json("id"), title: `Contrat ${__VU}-${__ITER}`, amount: 1000 + __ITER }), p);
    if (!check(o, { "opportunité créée": (r) => r.status === 201 })) return;
    const id = o.json("id");
    const start = Date.now();
    for (const stage of ["QUALIFIED", "PROPOSAL", "WON"]) {
      const r = http.patch(`${BASE}/api/v1/opportunities/${id}/stage`, JSON.stringify({ stage }), p);
      check(r, { [`étape ${stage}`]: (x) => x.status === 200 });
    }
    wonLatency.add(Date.now() - start);
  });
  sleep(1);
}
