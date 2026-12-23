import itertools

_ids = itertools.count(1)


def send(client, topic, data, event_id=None):
    ce = {"id": event_id or f"evt-{next(_ids)}", "topic": topic, "type": f"{topic}.v1", "data": data}
    return client.post("/events/ingest", json=ce).json()


def seed(client):
    send(client, "crm.auth.user-created", {"userId": 3, "fullName": "Youssef Trabelsi", "role": "COMMERCIAL"})
    send(client, "crm.customer.created", {"customerId": 1, "name": "Carthage Digital", "ownerId": 3})
    send(client, "crm.customer.created", {"customerId": 2, "name": "Sfax Logistique", "ownerId": 3})
    send(client, "crm.sales.lead-created", {"leadId": 1, "ownerId": 3, "source": "WEBSITE"})
    for opp, stage, amount in [(1, "NEGOTIATION", 1000), (2, "NEW", 500), (3, "LOST", 200)]:
        send(client, "crm.sales.opportunity-stage-changed", {"opportunityId": opp, "customerId": 1, "ownerId": 3,
                                                             "toStage": stage, "amount": amount,
                                                             "occurredAt": "2026-12-01T10:00:00Z"})


def test_kpis_from_events(client):
    seed(client)
    send(client, "crm.sales.opportunity-won", {"opportunityId": 1, "customerId": 1, "ownerId": 3, "amount": 1000,
                                               "occurredAt": "2026-12-02T10:00:00Z"})
    send(client, "crm.activity.task-due", {"activityId": 1, "assigneeId": 3, "dueAt": "2026-12-03T10:00:00Z"})

    kpi = client.get("/api/v1/analytics/dashboard").json()
    assert kpi["wonRevenue"] == 1000 and kpi["wonCount"] == 1 and kpi["lostCount"] == 1
    assert kpi["conversionRate"] == 0.5
    assert kpi["openPipelineAmount"] == 500
    assert {s["stage"]: s["count"] for s in kpi["opportunitiesByStage"]}["NEW"] == 1
    owner = kpi["activityByOwner"][0]
    assert owner["ownerName"] == "Youssef Trabelsi" and owner["opportunitiesWon"] == 1 and owner["tasksDue"] == 1
    assert kpi["customersCount"] == 2 and kpi["leadsCount"] == 1 and kpi["cached"] is False


def test_cache_is_used_then_invalidated_by_new_event(client, fake_dapr):
    seed(client)
    assert client.get("/api/v1/analytics/dashboard").json()["cached"] is False
    assert client.get("/api/v1/analytics/dashboard").json()["cached"] is True
    send(client, "crm.customer.deleted", {"customerId": 2, "reason": "GDPR_ERASURE"})
    kpi = client.get("/api/v1/analytics/dashboard").json()
    assert kpi["cached"] is False and kpi["customersCount"] == 1


def test_out_of_order_events_and_idempotence(client):
    seed(client)
    send(client, "crm.sales.opportunity-won", {"opportunityId": 2, "customerId": 1, "ownerId": 3, "amount": 500,
                                               "occurredAt": "2026-12-05T10:00:00Z"}, event_id="won-2")
    # Événement plus ancien arrivé en retard : ignoré
    send(client, "crm.sales.opportunity-stage-changed", {"opportunityId": 2, "customerId": 1, "ownerId": 3,
                                                         "toStage": "QUALIFIED", "amount": 500,
                                                         "occurredAt": "2026-12-04T10:00:00Z"})
    # Doublon : ignoré
    assert send(client, "crm.sales.opportunity-won", {"opportunityId": 2}, event_id="won-2") == {"status": "SUCCESS"}
    kpi = client.get("/api/v1/analytics/dashboard").json()
    assert kpi["wonCount"] == 1


def test_invalid_or_unknown_events_are_dropped(client):
    assert send(client, "crm.inconnu", {"x": 1}) == {"status": "DROP"}
    assert send(client, "crm.customer.created", {"customerId": 1}) == {"status": "DROP"}
    assert client.post("/events/ingest", json={"id": "x", "topic": "crm.customer.created"}).json() == {"status": "DROP"}


def test_empty_dashboard(client):
    kpi = client.get("/api/v1/analytics/dashboard").json()
    assert kpi["wonRevenue"] == 0 and kpi["conversionRate"] == 0.0 and kpi["activityByOwner"] == []


def test_business_metrics_reflect_pipeline(client, session_factory):
    from prometheus_client import CollectorRegistry, generate_latest

    from app.services.business_metrics import PipelineCollector

    send(client, "crm.sales.opportunity-won", {"opportunityId": 1, "customerId": 1, "ownerId": 3, "amount": 1000,
                                               "occurredAt": "2026-12-02T10:00:00Z"})
    registry = CollectorRegistry()
    registry.register(PipelineCollector(session_factory))
    text = generate_latest(registry).decode()
    assert 'crm_pipeline_opportunities{stage="WON"} 1.0' in text
    assert "crm_won_revenue 1000.0" in text
    assert "crm_conversion_rate 1.0" in text


def test_business_metrics_survive_database_errors():
    from app.services.business_metrics import PipelineCollector

    def broken():
        raise RuntimeError("base indisponible")

    assert list(PipelineCollector(broken).collect()) == []
