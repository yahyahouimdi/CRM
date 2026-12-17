-- Données de démonstration cohérentes avec les seeds des autres services :
-- clients 1..5 (customer-service), commerciaux 3 et 4 (auth-service).
-- Les événements correspondants sont écrits dans l'outbox pour alimenter analytics-service.
INSERT INTO leads (id, title, company_name, contact_name, source, status, owner_id) VALUES
 (1, 'Refonte du site e-commerce',     'Djerba Hôtels',     'Sami Ferchichi', 'WEBSITE',   'NEW',       3),
 (2, 'Équipement réseau des agences',  'Banque du Sahel',   'Hela Karoui',    'EVENT',     'NEW',       4),
 (3, 'ERP pour atelier de confection', 'Médina Textiles',   'Leila Bouaziz',  'REFERRAL',  'CONVERTED', 4),
 (4, 'Audit de sécurité',              'Gafsa Phosphates',  NULL,             'COLD_CALL', 'DISQUALIFIED', 3);
SELECT setval(pg_get_serial_sequence('leads', 'id'), (SELECT max(id) FROM leads));

INSERT INTO opportunities (id, title, customer_id, customer_name, amount, stage, expected_close_date, owner_id, lead_id, closed_at) VALUES
 (1, 'Migration cloud Kubernetes',     1, 'Carthage Digital',        48000.00, 'NEGOTIATION', current_date + 20, 3, NULL, NULL),
 (2, 'Suivi de flotte GPS',            2, 'Sfax Logistique',         22000.00, 'PROPOSAL',    current_date + 35, 3, NULL, NULL),
 (3, 'ERP atelier de confection',      3, 'Médina Textiles',         65000.00, 'WON',         current_date - 5,  4, 3,    now() - interval '5 days'),
 (4, 'Traçabilité des récoltes',       4, 'Atlas Agro',              15000.00, 'QUALIFIED',   current_date + 60, 4, NULL, NULL),
 (5, 'Maintenance prédictive navires', 5, 'Bizerte Marine Services', 30000.00, 'LOST',        current_date - 15, 3, NULL, now() - interval '15 days'),
 (6, 'Portail client',                 1, 'Carthage Digital',         9500.00, 'NEW',         current_date + 90, 3, NULL, NULL),
 (7, 'Formation DevOps',               2, 'Sfax Logistique',          7800.00, 'WON',         current_date - 30, 3, NULL, now() - interval '30 days');
SELECT setval(pg_get_serial_sequence('opportunities', 'id'), (SELECT max(id) FROM opportunities));

INSERT INTO outbox (id, pubsub, topic, subject, payload)
SELECT gen_random_uuid(), 'crm-events', 'crm.sales.lead-created', 'lead/' || id,
       json_build_object('leadId', id, 'ownerId', owner_id, 'source', source, 'occurredAt', created_at)::text
FROM leads ORDER BY id;

INSERT INTO outbox (id, pubsub, topic, subject, payload)
SELECT gen_random_uuid(), 'crm-events', 'crm.sales.opportunity-stage-changed', 'opportunity/' || id,
       json_build_object('opportunityId', id, 'customerId', customer_id, 'ownerId', owner_id,
                         'fromStage', NULL, 'toStage', stage, 'amount', amount, 'currency', currency,
                         'occurredAt', now())::text
FROM opportunities ORDER BY id;
