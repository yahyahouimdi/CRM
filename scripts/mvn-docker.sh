#!/usr/bin/env bash
# Lance Maven dans un conteneur JDK 21 (aucune installation de Java requise sur le poste).
# Le socket Docker est monté pour que Testcontainers puisse démarrer PostgreSQL.
# Usage : scripts/mvn-docker.sh <service> [goals maven...]   ex. scripts/mvn-docker.sh auth-service verify
set -euo pipefail
SERVICE="${1:?usage: $0 <service> [goals]}"; shift || true
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export MSYS_NO_PATHCONV=1   # Git Bash sous Windows : ne pas réécrire les chemins
docker run --rm \
  -v "$ROOT:/repo" -w "/repo/services/$SERVICE" \
  -v crm-m2-cache:/root/.m2 \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  --add-host=host.docker.internal:host-gateway \
  maven:3.9.16-eclipse-temurin-21-alpine \
  mvn -B -ntp "${@:-verify}"
