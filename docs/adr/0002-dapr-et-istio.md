# ADR 0002 : Dapr et Istio ensemble, mTLS assuré par Istio

- Statut : accepté
- Date : 2026-12-17

## Contexte

Le cours présente Dapr et Istio comme **complémentaires** et le sujet exige les deux.
Les deux injectent un sidecar dans chaque pod et les deux savent chiffrer le trafic entre
services (mTLS). Il faut éviter le double chiffrement et répartir clairement les rôles.

## Décision

| Responsabilité | Outil |
|---|---|
| Pub/Sub, state store, invocation de services, secrets, résilience applicative | **Dapr** (sidecar `daprd`) |
| mTLS, routage (canary, blue-green, mirroring), politiques d'autorisation, JWT à l'entrée, télémétrie réseau | **Istio** (sidecar Envoy) |

1. Istio en **mode sidecar** (et non ambient), mode le mieux documenté avec Dapr.
   `holdApplicationUntilProxyStarts: true` pour que l'application et `daprd` ne démarrent
   pas avant Envoy.
2. **mTLS assuré par Istio** : `PeerAuthentication` en mode `STRICT` sur le namespace
   `crm`.
3. **mTLS de Dapr désactivé** entre sidecars, pour ne pas chiffrer deux fois. D'après la
   documentation Dapr (page « Setup & configure mTLS certificates », consultée le
   2026-12-17), cela se fait à l'installation : `helm install ... --set global.mtls.enabled=false`
   (ou `dapr init -k --enable-mtls=false`). La documentation précise que **le plan de
   contrôle Dapr continue d'utiliser mTLS**.
4. Version cible : Dapr **1.19.3** (dernière stable au 2026-12-17), à confirmer en phase 3.
5. Les ports de `daprd` (3500 HTTP, 50001 gRPC) restent dans le mesh : l'invocation
   Dapr d'un service à l'autre passe donc par Envoy et profite du mTLS et des métriques
   Istio.

## Alternatives

- **mTLS des deux côtés** : fonctionne, mais double chiffrement (latence, CPU) et deux
  autorités de certification à gérer.
- **mTLS de Dapr seul, sans Istio** : pas de routage avancé (canary, mirroring), pas de
  politiques réseau L7 ni de Kiali.
- **Istio ambient** : moins de sidecars, mais cohabitation avec Dapr moins documentée.

## Conséquences

- Une seule autorité de certification pour le trafic applicatif (istiod).
- Les fonctions Dapr qui s'appuient sur l'identité mTLS de Dapr ne sont pas utilisables
  (la documentation cite le contrôle d'accès des workflows inter-applications) : le projet
  n'en a pas besoin. Les contrôles d'accès sont faits par les `AuthorizationPolicy` Istio.
- Pods à 3 conteneurs : plus de mémoire consommée (profil léger prévu).
- Point à revérifier en phase 3 : la page « service mesh » de la documentation Dapr n'a pas
  pu être consultée (404 le 2026-12-17) ; contrôler l'ordre de démarrage des sidecars et
  les éventuels ports à exclure de la capture Envoy.

## Lien avec le cours

Dapr simplifie le développement (le code ne connaît que des API locales), Istio gère la
connectivité et la sécurité (mTLS, RBAC, trafic, observabilité). Le projet montre les deux
ensemble, chacun dans son rôle.
