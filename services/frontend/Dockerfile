# syntax=docker/dockerfile:1
# ---- Étape 1 : build Vite (Node), jamais livrée en production ----
FROM node:22.24.0-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

# ---- Étape 2 : fichiers statiques servis par Nginx non-root (port 8080) ----
FROM nginxinc/nginx-unprivileged:1.31.7-alpine
COPY nginx/templates/ /etc/nginx/templates/
ENV NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1 \
    UPSTREAM_SUFFIX=""
COPY --from=build /src/dist /usr/share/nginx/html
USER 101
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=10s --retries=3 \
  CMD ["wget", "-qO-", "http://127.0.0.1:8080/health"]
