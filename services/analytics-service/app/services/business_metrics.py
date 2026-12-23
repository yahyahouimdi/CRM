"""Métriques MÉTIER exposées à Prometheus (tableau de bord Grafana « Métier CRM »).

Les compteurs des services (crm_opportunities_won_total...) sont propres à chaque pod et
repartent de zéro au redémarrage : parfaits pour des débits (rate), pas pour des totaux.
Les jauges ci-dessous sont recalculées à chaque collecte depuis la vue locale d'analytics
(alimentée par les événements Kafka) : elles donnent l'état réel du pipeline, identique sur
toutes les réplicas (agréger avec max() et non sum()).
"""
from __future__ import annotations

import logging
from collections.abc import Callable, Iterator

from prometheus_client.core import GaugeMetricFamily
from prometheus_client.registry import Collector
from sqlalchemy.orm import Session

from app.services.kpis import compute_dashboard

log = logging.getLogger(__name__)


class PipelineCollector(Collector):
    def __init__(self, session_factory: Callable[[], Session]) -> None:
        self._session_factory = session_factory

    def collect(self) -> Iterator[GaugeMetricFamily]:
        try:
            with self._session_factory() as s:
                kpis = compute_dashboard(s)
        except Exception as exc:  # noqa: BLE001 - une collecte ratée ne doit pas casser /metrics
            log.warning("Métriques métier indisponibles : %s", exc)
            return
        count = GaugeMetricFamily("crm_pipeline_opportunities", "Opportunités par étape du pipeline", labels=["stage"])
        amount = GaugeMetricFamily("crm_pipeline_amount", "Montant (TND) des opportunités par étape", labels=["stage"])
        for row in kpis["opportunitiesByStage"]:
            count.add_metric([row["stage"]], row["count"])
            amount.add_metric([row["stage"]], row["amount"])
        yield count
        yield amount
        yield GaugeMetricFamily("crm_won_revenue", "Chiffre d'affaires gagné (TND)", value=kpis["wonRevenue"])
        yield GaugeMetricFamily("crm_conversion_rate", "Taux de conversion gagnées / clôturées",
                                value=kpis["conversionRate"])
        yield GaugeMetricFamily("crm_customers", "Nombre de clients", value=kpis["customersCount"])
        yield GaugeMetricFamily("crm_leads", "Nombre de leads", value=kpis["leadsCount"])
