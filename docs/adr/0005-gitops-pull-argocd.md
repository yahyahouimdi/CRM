# ADR 0005 : GitOps en mode Pull avec Argo CD

- Statut : accepté
- Date : 2026-12-17

## Contexte

Il faut livrer en continu sur le cluster. Le cours oppose deux approches GitOps : **Push**
(la CI exécute `kubectl apply` sur le cluster) et **Pull** (un agent dans le cluster tire
l'état voulu depuis Git).

## Décision

1. **Git est la source unique de vérité** : l'état voulu du cluster est dans `deploy/`.
2. **CI (GitHub Actions)** : lint, tests, build, scan Trivy, push sur GHCR (tag = SHA court),
   puis **commit** du nouveau tag dans `deploy/overlays/dev`. La CI n'a **aucun accès** au
   cluster.
3. **CD (Argo CD)** dans le cluster : pattern « app of apps » (`deploy/argocd/`),
   `syncPolicy.automated` avec `prune: true` et `selfHeal: true`.
4. **Rollback** = `git revert` du commit fautif : Argo CD resynchronise.

## Alternatives

| Critère | Push (CI → kubectl) | Pull (Argo CD) |
|---|---|---|
| Accès au cluster | la CI détient un kubeconfig (accès entrant) | aucun accès entrant, le cluster tire |
| Dérive manuelle | non détectée | détectée et corrigée (self-heal) |
| Historique / audit | dans les logs de la CI | dans Git |
| Rollback | relancer un ancien pipeline | `git revert` |
| Simplicité initiale | plus simple | un composant de plus à installer |

Flux CD (autre outil Pull) : équivalent, mais l'interface d'Argo CD est plus parlante pour la
démonstration.

## Conséquences

- Sécurité : pas de secret du cluster dans GitHub.
- Démonstration du self-heal : un `kubectl scale` manuel est annulé par Argo CD.
- Les secrets ne pouvant pas être dans Git en clair, ils sont chiffrés avec Sealed Secrets
  (phase 7).

## Lien avec le cours

GitOps : Git comme source de vérité, Pull vs Push, détection et correction des dérives,
rollback par Git ; CI/CD et DevSecOps.
