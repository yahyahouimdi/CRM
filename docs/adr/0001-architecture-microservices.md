# ADR 0001 : Architecture microservices et découpage par domaine

- Statut : accepté
- Date : 2026-12-17

## Contexte

Le sujet impose une architecture microservices cloud native. Il faut décider comment
découper le CRM et quels langages utiliser, sans tomber dans un découpage trop fin
(« nano-services ») ingérable pour une petite équipe.

## Décision

Découpage par **domaine métier** (bounded contexts), un service par domaine :

| Service | Domaine | Langage |
|---|---|---|
| auth-service | identité, rôles, JWT | Spring Boot (Java 21) |
| customer-service | clients et contacts | Spring Boot |
| sales-service | leads et opportunités | Spring Boot |
| activity-service | tâches, appels, rendez-vous, notes | Python (FastAPI) |
| notification-service | e-mails et notifications in-app | Python (FastAPI) |
| analytics-service | KPIs du tableau de bord | Python (FastAPI) |
| frontend | interface web | React + Vite + TypeScript, servi par Nginx |

Chaque service a sa propre API REST `/api/v1`, sa base (ADR 0004), son image Docker, son
Deployment et son pipeline CI : il peut être livré **indépendamment**.

Spring Boot pour les domaines transactionnels (validation, JPA, sécurité JWT matures) ;
FastAPI pour les services orientés événements et agrégation (léger, asynchrone, rapide à
écrire). Ce mélange montre aussi que Dapr et Istio fonctionnent quel que soit le langage.

## Alternatives

- **Monolithe modulaire** : plus simple à exploiter, mais ne répond pas au sujet et
  empêche de démontrer le scaling et le déploiement indépendants.
- **Découpage plus fin** (un service pour les contacts, un pour les leads…) : trop de
  services pour la taille du projet, beaucoup d'appels réseau et de cohérence à terme.
- **Un seul langage** : plus homogène, mais le sujet cite Spring Boot et Python.

## Conséquences

- Positif : faible couplage, responsabilité unique, scaling par service (HPA), pannes
  isolées, équipes et technologies indépendantes.
- Négatif : complexité opérationnelle (réseau, supervision, traçage distribué), cohérence à
  terme entre services, données dupliquées. Compensé par Dapr, Istio et la stack
  d'observabilité.

## Lien avec le cours

Microservices et DevOps : composants faiblement couplés, responsabilité unique, déploiement
indépendant avec une API dédiée.
