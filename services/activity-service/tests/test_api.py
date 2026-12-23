def test_crud_via_api(client):
    r = client.post("/api/v1/activities", json={"type": "MEETING", "subject": "Démo", "customerId": 1,
                                                 "dueAt": "2030-01-01T10:00:00Z"})
    assert r.status_code == 201
    activity = r.json()
    assert activity["ownerId"] == 3 and activity["dueAt"].startswith("2030-01-01")

    assert client.get("/api/v1/activities", params={"customerId": 1}).json()[0]["id"] == activity["id"]
    patched = client.patch(f"/api/v1/activities/{activity['id']}", json={"subject": "Démo v2"})
    assert patched.json()["subject"] == "Démo v2"
    assert client.post(f"/api/v1/activities/{activity['id']}/complete").json()["completed"] is True
    assert client.delete(f"/api/v1/activities/{activity['id']}").status_code == 204


def test_problem_details(client):
    r = client.get("/api/v1/activities/999")
    assert r.status_code == 404
    assert r.headers["content-type"].startswith("application/problem+json")
    assert r.json()["type"] == "https://crm.local/problems/not-found"

    r = client.post("/api/v1/activities", json={"type": "INCONNU", "subject": ""})
    assert r.status_code == 400 and "type" in r.json()["errors"]


def test_event_endpoint_is_idempotent(client, fake_dapr):
    ce = {"id": "evt-1", "type": "crm.sales.opportunity-won.v1",
          "data": {"opportunityId": 1, "ownerId": 3, "customerId": 1, "title": "Cloud"}}
    assert client.post("/events/opportunity-won", json=ce).json() == {"status": "SUCCESS"}
    assert client.post("/events/opportunity-won", json=ce).json() == {"status": "SUCCESS"}
    assert len(client.get("/api/v1/activities", params={"opportunityId": 1}).json()) == 1
    assert "processed:evt-1" in fake_dapr.state

    assert client.post("/events/opportunity-won", json={"id": "evt-2", "data": {}}).json() == {"status": "DROP"}
    assert client.post("/events/opportunity-won", json={"id": "evt-3"}).json() == {"status": "DROP"}


def test_health_and_metrics(client):
    assert client.get("/health/live").json() == {"status": "UP"}
    assert "http_requests_total" in client.get("/metrics").text or client.get("/metrics").status_code == 200


def test_listing_is_paginated(client):
    for i in range(3):
        client.post("/api/v1/activities", json={"type": "CALL", "subject": f"Appel {i}", "customerId": 7})
    first = client.get("/api/v1/activities", params={"customerId": 7, "size": 2}).json()
    second = client.get("/api/v1/activities", params={"customerId": 7, "size": 2, "page": 1}).json()
    assert len(first) == 2 and len(second) == 1
    assert {a["id"] for a in first}.isdisjoint(a["id"] for a in second)
    assert client.get("/api/v1/activities", params={"size": 500}).status_code == 400
