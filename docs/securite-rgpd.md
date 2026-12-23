# Sécurité (DevSecOps) et conformité RGPD

Un CRM traite par nature des **données personnelles** (noms, e-mails, téléphones des
contacts). Cette page décrit les mesures techniques du projet, couche par couche, puis la
mise en œuvre du RGPD.

## 1. Défense en profondeur

| Couche | Mesure | Fichiers |
|---|---|---|
| Entrée | une seule porte : l'Istio Ingress Gateway ; aucun Service applicatif en NodePort/LoadBalancer | `deploy/istio/gateway.yaml` |
| Authentification | JWT RS256 émis par auth-service (clé privée dans un SealedSecret), vérifié **deux fois** : à la Gateway / par les sidecars (`RequestAuthentication`, JWKS d'auth-service) et par chaque service (Spring Security, FastAPI) | `deploy/istio/request-authentication.yaml`, ADR 0011 |
| Autorisation | `AuthorizationPolicy` *deny-by-default* ; ouvertures explicites par service, méthode et rôle (suppression de client réservée à MANAGER/ADMIN ; analytics joignable seulement depuis la Gateway) ; contrôle applicatif `@PreAuthorize` en second rideau | `deploy/istio/authorization-policies.yaml` |
| Transport | **mTLS STRICT** entre tous les pods du namespace `crm` (certificats SPIFFE émis et renouvelés par istiod) | `deploy/istio/mtls.yaml` |
| Réseau | `NetworkPolicy` deny-all dans `crm` et `crm-data`, puis ouvertures explicites (Gateway → crm, crm → crm-data sur les seuls ports des bases et brokers, opérateurs, Prometheus) | `deploy/security/network-policies.yaml` |
| Pods | non-root, `readOnlyRootFilesystem`, `capabilities: drop ALL`, `seccompProfile: RuntimeDefault`, pas d'élévation de privilèges, `ServiceAccount` dédié par service | `deploy/base/*/deployment.yaml` |
| Secrets | Sealed Secrets : chiffrés dans Git, déchiffrés uniquement dans le cluster ; valeurs générées aléatoirement, jamais en clair dans le dépôt | `scripts/seal-secrets.sh`, ADR 0008 |
| Chaîne logicielle | hadolint, Checkstyle + SpotBugs, ruff + bandit, Trivy (images : échec si CRITICAL ; manifests ; secrets), images épinglées, pas d'image Bitnami | `.github/workflows/` |
| Données | une base PostgreSQL par service, identifiants distincts : un service compromis n'accède pas aux autres bases | `deploy/data/postgres/` |

Pourquoi deux mécanismes réseau (Istio et NetworkPolicy) ? Istio filtre en L7 sur
l'**identité** cryptographique (qui appelle, avec quel JWT, quelle méthode) ;
la NetworkPolicy filtre en L3/L4 dans le CNI et protège aussi ce qui est hors du maillage
(couche données, pods sans sidecar).

## 2. RGPD

### 2.1 Droit à l'effacement (article 17)

```
DELETE /api/v1/customers/{id}/gdpr        (rôle MANAGER ou ADMIN ; 202 Accepted)
```

1. customer-service supprime le client et ses contacts, et écrit dans la même transaction
   l'événement `crm.customer.deleted` (`reason: GDPR_ERASURE`, `requestedBy`) dans l'outbox ;
2. le relais publie l'événement sur Kafka (Dapr `crm-events`) ;
3. chaque service purge ou anonymise **ses propres** données (aucun accès à la base d'un
   autre) :

| Service | Traitement | Pourquoi ce choix |
|---|---|---|
| customer-service | suppression du client et des contacts | source des données personnelles |
| sales-service | nom du client remplacé par « Client supprimé » dans les opportunités | le montant et l'étape restent nécessaires au suivi commercial et comptable ; ils ne permettent plus d'identifier la personne |
| activity-service | suppression des activités du client | sujets et descriptions libres : risque élevé de données personnelles |
| analytics-service | suppression de la projection du client | les agrégats (CA, taux de conversion) sont anonymes et conservés |
| notification-service | non traité (limite, voir § 4) : liste bornée des dernières notifications in-app de chaque commercial, qui peut citer le nom du client | – |

Preuve de bout en bout : `MODE=k8s bash tests/e2e/gdpr.sh` (crée des données
personnelles dans 4 services, vérifie qu'un commercial ne peut pas exercer l'effacement
(403), l'exécute en manager, vérifie la propagation dans chaque service, l'entrée d'audit,
et l'absence de l'e-mail en clair dans les logs).

Consommateurs **idempotents** (clé = id du CloudEvent) et **dead-letter topic** : un
effacement n'est jamais perdu ni appliqué deux fois.

### 2.2 Minimisation dans les logs

- Logs JSON structurés avec `trace_id`.
- Masquage systématique avant écriture : e-mails → `***@***`, téléphones → `***TEL***`,
  adresses IP → `***IP***` (Java : `MaskingJsonGeneratorDecorator` de logstash-logback ;
  Python : filtre `mask_pii` dans `app/core/logging.py`).
- Journaux d'accès Envoy : format personnalisé **sans IP du client ni User-Agent**
  (`deploy/istio/install/istio-operator.yaml`).
- Rétention limitée dans Loki (72 h, `observability/values/loki.yaml`).

### 2.3 Journal d'audit (article 30, ISO 27001 A.8.15)

customer-service enregistre chaque accès aux données clients (ADR 0013) : **qui**
(identifiant, nom, rôles), **quoi** (action `READ`, `SEARCH`, `CREATE`, `UPDATE`, `DELETE`,
`GDPR_ERASURE`, ressource et identifiant), **quand**, avec quel **résultat** (statut HTTP,
y compris les refus 403) et le `trace_id`.

- Table `audit_log` dans `customer_db` (aucune donnée personnelle du client copiée, seulement
  son identifiant) ; écrite dans une transaction séparée : un incident d'audit ne bloque
  pas la requête.
- Consultation réservée aux administrateurs : `GET /api/v1/audit?customerId=&actorId=`.

### 2.4 Autres principes

| Principe RGPD | Mise en œuvre |
|---|---|
| Sécurité du traitement (art. 32) | chiffrement en transit (mTLS), contrôle d'accès par rôle, secrets chiffrés, scans de vulnérabilités |
| Protection dès la conception (art. 25) | base par service (cloisonnement), masquage par défaut, événements ne transportant que le strict nécessaire (identifiants, pas de coordonnées) |
| Limitation de la conservation | TTL des clés d'idempotence (7 jours), liste in-app bornée par utilisateur, rétention Loki (72 h) / Prometheus |

## 3. Correspondance avec d'autres référentiels

| Exigence | Où |
|---|---|
| PCI-DSS (si paiement) : segmentation réseau, chiffrement, journalisation | NetworkPolicy, mTLS, audit (le CRM ne stocke aucune donnée de carte) |
| ISO 27001 A.8.15 (journalisation), A.8.24 (cryptographie), A.5.15 (contrôle d'accès) | audit_log, mTLS + Sealed Secrets, AuthorizationPolicy + rôles JWT |

## 4. Limites

- notification-service ne s'abonne pas encore à `crm.customer.deleted` : les notifications
  in-app déjà reçues (liste bornée par utilisateur dans Redis) peuvent encore citer le nom du
  client. Correctif : un abonnement de plus et un filtrage de la liste.
- Les sauvegardes PostgreSQL (si activées) contiendraient encore les données effacées
  jusqu'à expiration de leur rétention : à documenter dans le registre des traitements.
- Les messages déjà présents dans Kafka (rétention 7 jours) contiennent le nom du client
  dans `crm.customer.created` : un compactage ou un chiffrement par client (*crypto-shredding*)
  serait l'étape suivante.
- Pas de TLS public à la Gateway sur kind (en production : certificat cert-manager / Let's Encrypt).

## Lien avec le cours

- **Sécurité des microservices** : zéro confiance (mTLS + identité de service),
  JWT, AuthorizationPolicy, NetworkPolicy, moindre privilège des conteneurs.
- **DevSecOps** : la sécurité dans la CI (Trivy, SAST, hadolint) et dans Git (Sealed
  Secrets), pas seulement en production.
- **Conformité RGPD / PCI-DSS / ISO 27001** : droit à l'oubli démontré de bout en bout,
  masquage des logs, journal d'audit.
- **Administration OSI** : gestion de la sécurité (voir `docs/administration-osi.md`).
