"""Intégration : migrations Alembic et calcul des KPIs sur un vrai PostgreSQL (Testcontainers)."""
import pytest

pytest.importorskip("testcontainers.postgres")


@pytest.mark.integration
def test_migrations_and_kpis_on_postgres():
    from alembic import command
    from alembic.config import Config
    from sqlalchemy import create_engine
    from sqlalchemy.orm import sessionmaker
    from testcontainers.postgres import PostgresContainer

    from app.services import projections
    from app.services.kpis import compute_dashboard

    with PostgresContainer("postgres:18.7-alpine", driver="psycopg") as pg:
        cfg = Config("alembic.ini")
        cfg.attributes["url"] = pg.get_connection_url()
        command.upgrade(cfg, "head")
        with sessionmaker(bind=create_engine(pg.get_connection_url()))() as s:
            projections.user_created(s, {"userId": 4, "fullName": "Sarra Gharbi", "role": "COMMERCIAL"})
            projections.opportunity_won(s, {"opportunityId": 3, "customerId": 3, "ownerId": 4, "amount": 65000})
            s.commit()
            kpi = compute_dashboard(s)
    assert kpi["wonRevenue"] == 65000.0
    assert kpi["activityByOwner"][0]["ownerName"] == "Sarra Gharbi"
