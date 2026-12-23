# ADR 0011 : validation des JWT par Istio et accès d'istiod au JWKS

- Statut : accepté
- Date : 2026-12-23

## Contexte

Le JWT RS256 émis par auth-service est validé par chaque service (Spring Security, PyJWT).
Istio doit aussi le valider (`RequestAuthentication`) pour appliquer des règles par rôle
(`AuthorizationPolicy` : seuls MANAGER et ADMIN suppriment un client). istiod télécharge le
JWKS sur `http://auth-service.crm:8080/.well-known/jwks.json`, mais istiod n'a pas de sidecar :
avec le mTLS STRICT sur le namespace `crm`, sa requête en clair serait refusée.

## Décision

- `PeerAuthentication` **PERMISSIVE uniquement sur le port 8080 d'auth-service** ; le reste
  du namespace reste STRICT.
- L'`AuthorizationPolicy` d'auth-service n'accepte sans identité mTLS que
  `GET /.well-known/jwks.json` (clé PUBLIQUE). Login et API utilisateurs exigent l'identité de
  l'Ingress Gateway.
- Validation à la Gateway et dans chaque sidecar (défense en profondeur), en plus des services.

## Alternatives

- Clés JWKS recopiées en dur dans la `RequestAuthentication` : rotation manuelle et risque
  d'oubli.
- `PILOT_JWT_ENABLE_REMOTE_JWKS=envoy` (Envoy télécharge lui-même) : moins documenté et le
  comportement dépend de la version.

## Conséquences

- Exception de mTLS limitée, documentée et vérifiable (`istioctl x describe pod`).
- Une rotation de clé côté auth-service est prise en compte automatiquement.

## Lien avec le cours

Istio : mTLS, RBAC (AuthorizationPolicy), sécurité Zero Trust ; principe du moindre privilège.
