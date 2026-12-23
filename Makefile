# Makefile du CRM cloud native.
# Sous Windows : utiliser Git Bash ou WSL (les scripts sont en bash).
# Les cibles marquées (phase N) deviennent fonctionnelles à la phase indiquée.

SHELL := /usr/bin/env bash
.DEFAULT_GOAL := help

CLUSTER_NAME  ?= crm
OVERLAY       ?= dev
IMAGE_TAG     ?= $(shell git rev-parse --short HEAD 2>/dev/null || echo dev)
REGISTRY      ?= ghcr.io/CHANGE-ME/crm-cloud-native
JAVA_SERVICES := auth-service customer-service sales-service
PY_SERVICES   := activity-service notification-service analytics-service
SERVICES      := $(JAVA_SERVICES) $(PY_SERVICES) frontend

.PHONY: help
help: ## Affiche cette aide
	@grep -E '^[a-zA-Z0-9_-]+:.*?## ' $(MAKEFILE_LIST) | \
	  awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-20s\033[0m %s\n", $$1, $$2}'

# ---------------------------------------------------------------- local (phase 1)
.PHONY: compose-up compose-down compose-logs e2e-compose
compose-up: ## (phase 1) Démarre l'environnement local Docker Compose
	@test -f .env || cp .env.example .env
	docker compose up -d --build

compose-down: ## (phase 1) Arrête l'environnement local et supprime les volumes
	docker compose down -v

compose-logs: ## (phase 1) Suit les logs de tous les conteneurs
	docker compose logs -f --tail=100

e2e-compose: ## (phase 1) Scénario de bout en bout sur Docker Compose
	BASE_URL=http://localhost:3000 bash tests/e2e/scenario.sh

# ---------------------------------------------------------------- build / tests
.PHONY: build test lint venvs
build: ## (phase 1) Construit les images Docker de tous les services
	@for s in $(SERVICES); do \
	  echo ">> build $$s:$(IMAGE_TAG)"; \
	  docker build -t $(REGISTRY)/$$s:$(IMAGE_TAG) services/$$s || exit 1; \
	done

# Java : Maven dans un conteneur JDK 21 (pas d'installation locale requise), Testcontainers inclus.
# Python : virtualenv par service (créé par « make venvs »).
PY = $(if $(wildcard .venv/Scripts/python.exe),.venv/Scripts/python,.venv/bin/python)

venvs: ## (phase 1) Crée les virtualenvs Python 3.12 des services FastAPI
	@for s in $(PY_SERVICES); do (cd services/$$s && (py -3.12 -m venv .venv 2>/dev/null || python3.12 -m venv .venv) \
	  && $(PY) -m pip install -q -r requirements-dev.txt) || exit 1; done

test: ## (phase 1) Tests unitaires + intégration (Testcontainers) de tous les services
	@for s in $(JAVA_SERVICES); do bash scripts/mvn-docker.sh $$s -q verify || exit 1; done
	@for s in $(PY_SERVICES); do (cd services/$$s && $(PY) -m pytest -q) || exit 1; done
	cd services/frontend && npm ci --no-audit --no-fund && npm test

lint: ## (phase 1) Lint : ruff + bandit (Python), eslint (frontend), hadolint (Dockerfiles)
	@for s in $(PY_SERVICES); do (cd services/$$s && $(PY) -m ruff check . && $(PY) -m bandit -q -r app) || exit 1; done
	cd services/frontend && npm run lint
	@for s in $(SERVICES); do docker run --rm -i hadolint/hadolint:v2.16.1 < services/$$s/Dockerfile || exit 1; done

# ---------------------------------------------------------------- Kubernetes (phases 2+)
# Les manifests de base référencent crm/<service>:dev (images construites localement puis
# chargées dans kind) ; la CI réécrit ces images vers GHCR dans l'overlay suivi par Argo CD.
LOCAL_TAG := dev
LIGHT     ?=

.PHONY: up down cluster seal-secrets platform k8s-images load-images deploy status e2e e2e-gdpr ui
up: ## (phase 2+) Tout en une commande : cluster + plateforme + application (OVERLAY=light LIGHT=1 : 16 Go)
	OVERLAY=$(OVERLAY) LIGHT=$(LIGHT) CLUSTER_NAME=$(CLUSTER_NAME) bash scripts/up.sh

down: ## (phase 2) Supprime le cluster kind (les caches d'images sont conservés)
	kind delete cluster --name $(CLUSTER_NAME)

cluster: ## (phase 2) Crée le cluster kind (1 control-plane + 2 workers) + metrics-server + namespaces
	bash scripts/bootstrap-cluster.sh $(CLUSTER_NAME)

seal-secrets: ## (phase 2) Installe Sealed Secrets, génère les secrets (.secrets/) et les chiffre (deploy/secrets/)
	bash scripts/install-platform.sh sealed-secrets
	bash scripts/seal-secrets.sh

platform: ## (phase 2+) Opérateurs + données, Dapr, Istio, observabilité, KEDA, Argo CD (LIGHT=1 : sans Loki/Tempo)
	LIGHT=$(LIGHT) bash scripts/install-platform.sh

k8s-images: ## (phase 2) Construit les images locales crm/<service>:dev
	@for s in $(SERVICES); do docker build -q -t crm/$$s:$(LOCAL_TAG) services/$$s || exit 1; done

load-images: ## (phase 2) Charge les images locales dans kind
	@for s in $(SERVICES); do kind load docker-image crm/$$s:$(LOCAL_TAG) --name $(CLUSTER_NAME) || exit 1; done

deploy: ## (phase 2) Déploie l'application (OVERLAY=dev|light|prod), puis Istio et les NetworkPolicies
	kubectl apply -k deploy/overlays/$(OVERLAY)
	kubectl apply -k deploy/istio
	kubectl apply -k deploy/security
	kubectl -n crm rollout status deploy --timeout=600s

status: ## (phase 2) État des pods du projet
	kubectl get pods -n crm -o wide; kubectl get pods -n crm-data; kubectl get hpa,scaledobject -n crm

e2e: ## (phase 2) Scénario de bout en bout via l'Istio Ingress Gateway
	MODE=k8s bash tests/e2e/scenario.sh

e2e-gdpr: ## (phase 8) Droit à l'effacement RGPD de bout en bout
	MODE=k8s bash tests/e2e/gdpr.sh

ui: ## (phase 5) Port-forwards vers Grafana, Prometheus, Kiali, Argo CD, RabbitMQ, Mailpit, Dapr
	bash scripts/ui.sh

# ---------------------------------------------------------------- démos (phases 2-7)
.PHONY: switch-broker demo-rolling demo-canary demo-blue-green demo-shadowing demo-fault demo-gitops demo-selfheal demo-alert load-test
switch-broker: ## (phase 3) Bascule le broker des notifications : make switch-broker BROKER=redis
	bash scripts/switch-broker.sh $(BROKER) --k8s

demo-rolling: ## (phase 2) Rolling update sans interruption puis rollout undo
	bash scripts/demo-rolling-update.sh

demo-canary: ## (phase 4) Canary 90/10 -> 50/50 -> 100 sur customer-service
	bash scripts/demo-canary.sh

demo-blue-green: ## (phase 4) Bascule Blue-Green du frontend
	bash scripts/demo-blue-green.sh

demo-shadowing: ## (phase 4) Mirroring du trafic de sales-service vers v2
	bash scripts/demo-shadowing.sh

demo-fault: ## (phase 4) Injection de latence et d'erreurs (Istio) ; « make demo-fault-stop » pour arrêter
	bash scripts/demo-fault-injection.sh delay

demo-alert: ## (phase 5) Coupe une base PostgreSQL et attend l'alerte CRMDatabaseDown
	bash scripts/demo-alert.sh

demo-gitops: ## (phase 7) Argo CD sur un dépôt Git local (cluster) ; puis MODE=change ou MODE=revert
	OVERLAY=$(OVERLAY) bash scripts/demo-gitops-local.sh $(MODE)

demo-selfheal: ## (phase 7) Dérive manuelle corrigée par Argo CD
	bash scripts/demo-selfheal.sh

load-test: ## (phase 6) Test de charge k6 + suivi des HPA (SCALE=0.5 pour une version courte)
	bash scripts/load-test.sh
