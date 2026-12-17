# ADR 0006 : Kustomize pour nos services, Helm pour les composants tiers

- Statut : accepté
- Date : 2026-12-17

## Contexte

Il faut empaqueter les manifests de 7 composants applicatifs et installer de nombreux
composants tiers (Istio, Dapr, opérateurs, kube-prometheus-stack, Loki, Tempo, KEDA, Argo CD).

## Décision

- **Kustomize** pour nos services : `deploy/base/<service>` (Deployment, Service, ConfigMap,
  PDB, Subscriptions Dapr) et overlays `dev`, `prod`, `light` (réplicas, ressources, tags
  d'image). YAML lisible et pur, sans moteur de templates, intégré à `kubectl apply -k` et à
  Argo CD ; la CI met à jour le tag avec `kustomize edit set image`.
- **Helm** pour les composants tiers : ce sont les charts officiels publiés par les
  éditeurs, avec des versions épinglées et des fichiers de valeurs versionnés dans
  `observability/` et `infra/`.

## Alternatives

- **Helm partout** (un chart générique `charts/microservice`) : très factorisé, mais
  templates Go moins lisibles et différences entre environnements cachées dans les valeurs.
- **Kustomize partout** : il faudrait réécrire les charts des éditeurs.

## Conséquences

- Deux outils à connaître, chacun utilisé là où il est le plus naturel.
- Les différences entre environnements sont explicites (patches d'overlay).

## Lien avec le cours

Infrastructure as Code, Kubernetes (Deployments, ConfigMaps, Secrets), GitOps (Argo CD lit
directement les overlays Kustomize).
