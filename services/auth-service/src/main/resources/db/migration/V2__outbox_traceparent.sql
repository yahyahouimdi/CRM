-- Contexte de trace W3C (traceparent) de la requête qui a produit l'événement : le relais de
-- l'outbox le renvoie à Dapr pour obtenir une trace complète requête -> Kafka -> consommateurs.
ALTER TABLE outbox ADD COLUMN traceparent VARCHAR(55);
