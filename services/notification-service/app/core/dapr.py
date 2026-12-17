"""Client minimal de l'API HTTP du sidecar Dapr (localhost:3500).

Le code métier n'utilise QUE cette API : aucun client Kafka, RabbitMQ ou Redis.
"""
from __future__ import annotations

import json
from typing import Any

import httpx

from app.core.config import get_settings

CLOUDEVENTS_JSON = "application/cloudevents+json"


class DaprClient:
    def __init__(self, base_url: str | None = None, timeout: float = 5.0) -> None:
        self._http = httpx.Client(base_url=base_url or get_settings().dapr_base_url, timeout=timeout)

    def publish_cloud_event(self, pubsub: str, topic: str, cloud_event: dict[str, Any],
                            partition_key: str | None = None) -> None:
        """Publie une enveloppe CloudEvent complète : Dapr conserve notre ``id``."""
        params = {"metadata.partitionKey": partition_key} if partition_key else None
        response = self._http.post(f"/v1.0/publish/{pubsub}/{topic}", params=params,
                                   content=json.dumps(cloud_event, default=str),
                                   headers={"Content-Type": CLOUDEVENTS_JSON})
        response.raise_for_status()

    def publish(self, pubsub: str, topic: str, data: dict[str, Any]) -> None:
        """Publication simple : Dapr enveloppe la donnée dans un CloudEvent."""
        response = self._http.post(f"/v1.0/publish/{pubsub}/{topic}", content=json.dumps(data, default=str),
                                   headers={"Content-Type": "application/json"})
        response.raise_for_status()

    def get_state(self, store: str, key: str) -> tuple[Any | None, str | None]:
        """Retourne (valeur, etag) ; (None, None) si la clé est absente."""
        response = self._http.get(f"/v1.0/state/{store}/{key}")
        response.raise_for_status()
        if response.status_code == 204 or not response.content:
            return None, None
        return response.json(), response.headers.get("ETag")

    def save_state(self, store: str, key: str, value: Any, ttl_seconds: int | None = None,
                   etag: str | None = None) -> None:
        item: dict[str, Any] = {"key": key, "value": value}
        if ttl_seconds:
            item["metadata"] = {"ttlInSeconds": str(ttl_seconds)}
        if etag:
            item["etag"] = etag
            item["options"] = {"concurrency": "first-write"}
        response = self._http.post(f"/v1.0/state/{store}", content=json.dumps([item], default=str),
                                   headers={"Content-Type": "application/json"})
        response.raise_for_status()

    def delete_state(self, store: str, key: str) -> None:
        self._http.delete(f"/v1.0/state/{store}/{key}").raise_for_status()

    def invoke_get(self, app_id: str, path: str, authorization: str | None = None) -> Any:
        """Dapr service invocation (résolution, retries, mTLS/traces fournis par la plateforme)."""
        headers = {"Authorization": authorization} if authorization else {}
        response = self._http.get(f"/v1.0/invoke/{app_id}/method/{path.lstrip('/')}", headers=headers)
        response.raise_for_status()
        return response.json()
