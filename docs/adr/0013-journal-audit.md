# ADR 0013 : journal d'audit des accès aux données clients

- Statut : accepté
- Date : 2026-12-23

## Contexte

Le RGPD (registre et traçabilité des traitements, art. 30 et 32) et ISO 27001 (A.8.15,
journalisation) demandent de pouvoir répondre à « qui a consulté ou modifié ce client, quand ? ».

## Décision

- customer-service enregistre CHAQUE appel à `/api/v1/customers/**` et `/api/v1/contacts/**`,
  y compris les refus (403), dans une table `audit_log` de SA base : utilisateur, rôles, action
  métier (SEARCH, READ, CREATE, UPDATE, DELETE, GDPR_ERASURE), ressource, statut HTTP, trace_id.
- Une ligne de log JSON « AUDIT » est aussi émise (recherche dans Loki / Grafana).
- Consultation : `GET /api/v1/audit?customerId=...` réservée au rôle ADMIN.
- Aucune donnée personnelle du client n'est copiée dans le journal (seulement son identifiant),
  il survit donc au droit à l'oubli : on garde la preuve de l'effacement, pas les données.

## Alternatives

- Audit au niveau de la Gateway (journaux d'accès Envoy) : pas d'identité métier ni d'action.
- Service d'audit central alimenté par événements : plus découplé, mais un service de plus.

## Conséquences

- Écriture en transaction séparée : un incident d'audit ne bloque pas la requête (journalisé).
- Rétention à définir avec le DPO (ex. 1 an) : purge planifiée à ajouter.

## Lien avec le cours

Conformité RGPD / ISO 27001, sécurité (traçabilité), supervision (logs).
