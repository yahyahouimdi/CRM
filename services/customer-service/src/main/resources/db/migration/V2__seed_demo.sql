-- Données de démonstration (entreprises fictives). Les owner_id 3 et 4 correspondent aux
-- commerciaux créés par le seed d'auth-service. Chaque client crée aussi son événement
-- crm.customer.created dans l'outbox : analytics-service reçoit ainsi les données de démo.
INSERT INTO customers (id, name, industry, website, city, country, owner_id) VALUES
 (1, 'Carthage Digital',        'Informatique', 'https://carthage-digital.example', 'Tunis',   'Tunisie', 3),
 (2, 'Sfax Logistique',         'Transport',    'https://sfax-logistique.example',  'Sfax',    'Tunisie', 3),
 (3, 'Médina Textiles',         'Textile',      'https://medina-textiles.example',  'Monastir','Tunisie', 4),
 (4, 'Atlas Agro',              'Agroalimentaire', NULL,                            'Béja',    'Tunisie', 4),
 (5, 'Bizerte Marine Services', 'Maritime',     NULL,                               'Bizerte', 'Tunisie', 3);
SELECT setval(pg_get_serial_sequence('customers', 'id'), (SELECT max(id) FROM customers));

INSERT INTO contacts (customer_id, first_name, last_name, email, phone, job_title) VALUES
 (1, 'Amine',  'Jlassi',   'amine.jlassi@carthage-digital.example', '+216 71 000 001', 'DSI'),
 (1, 'Ines',   'Mansour',  'ines.mansour@carthage-digital.example', '+216 71 000 002', 'Acheteuse'),
 (2, 'Karim',  'Haddad',   'karim.haddad@sfax-logistique.example',  '+216 74 000 003', 'Directeur général'),
 (3, 'Leila',  'Bouaziz',  'leila.bouaziz@medina-textiles.example', '+216 73 000 004', 'Responsable achats'),
 (4, 'Nizar',  'Chaabane', 'nizar.chaabane@atlas-agro.example',     '+216 78 000 005', 'Gérant'),
 (5, 'Olfa',   'Saidi',    'olfa.saidi@bizerte-marine.example',     '+216 72 000 006', 'Directrice financière');

INSERT INTO outbox (id, pubsub, topic, subject, payload)
SELECT gen_random_uuid(), 'crm-events', 'crm.customer.created', 'customer/' || id,
       json_build_object('customerId', id, 'name', name, 'industry', industry, 'city', city,
                         'ownerId', owner_id, 'occurredAt', now())::text
FROM customers ORDER BY id;
