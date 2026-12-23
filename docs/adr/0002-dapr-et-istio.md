# ADR 0002 : Dapr et Istio ensemble, mTLS assuré par Istio

- Statut : accepté, **révisé en phase 3** (2026-12-23, voir « Révision »)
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
4. Version : Dapr **1.19.3** (confirmée en phase 3).
5. Les ports de `daprd` (3500 HTTP, 50001 gRPC) ne sortent pas du pod (localhost).
   *(Phase 3 : l'invocation daprd -> daprd passe finalement hors Envoy, voir « Révision ».)*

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
- Point revérifié en phase 3 : voir « Révision » ci-dessous.

## Révision (phase 3, 2026-12-23) : mTLS Dapr réactivé pour le seul port 50002

Constat sur le cluster : l'appel `daprd -> daprd` (service invocation, port interne
**50002**) est adressé à l'**IP du pod** cible, pas à un Service Kubernetes. Envoy ne le
reconnaît pas (journal d'accès : `PassthroughCluster`, drapeau `UC`) et l'envoie en clair ;
le sidecar cible, en mTLS **STRICT**, le rejette. Les services ne pouvaient plus lire le JWKS
d'auth-service (HTTP 500).

Décision révisée :

1. Le port 50002 est **exclu de la capture Envoy** (annotations
   `traffic.sidecar.istio.io/excludeInboundPorts: "9090,50002"` et
   `excludeOutboundPorts: "50002"` sur chaque Deployment).
2. Ce saut est chiffré et authentifié par le **mTLS de Dapr** (`global.mtls.enabled=true`,
   certificats SPIFFE émis par `dapr-sentry`) : il n'y a toujours **pas de double
   chiffrement**, chaque octet passe par un seul tunnel mTLS.
3. L'identité Dapr de l'appelant permet une **liste de contrôle d'accès** Dapr
   (`dapr/kubernetes/config.yaml` : refus par défaut, opérations autorisées par app-id),
   qui remplace l'`AuthorizationPolicy` Istio prévue sur le port 50002.
4. Tout le reste (Gateway -> services, services -> Kafka, PostgreSQL, Redis, RabbitMQ,
   SMTP) reste sous mTLS Istio / politiques Istio.

Points vérifiés en même temps : `holdApplicationUntilProxyStarts` est indispensable
(sinon `daprd` ne joint pas son plan de contrôle au démarrage) ; un port « server-first »
comme SMTP doit être déclaré en TCP (`tcp-smtp`) sinon la détection de protocole d'Envoy
attend le client et la connexion expire.

## Lien avec le cours

Dapr simplifie le développement (le code ne connaît que des API locales), Istio gère la
connectivité et la sécurité (mTLS, RBAC, trafic, observabilité). Le projet montre les deux
ensemble, chacun dans son rôle.
