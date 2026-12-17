"""Schéma initial d'analytics-service (base analytics_db) : vues alimentées par événements.

Revision ID: 0001
"""
import sqlalchemy as sa
from alembic import op

revision = "0001"
down_revision = None
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table("users_view",
                    sa.Column("user_id", sa.BigInteger, primary_key=True, autoincrement=False),
                    sa.Column("full_name", sa.String(120), nullable=False),
                    sa.Column("role", sa.String(20), nullable=False))
    op.create_table("customers_view",
                    sa.Column("customer_id", sa.BigInteger, primary_key=True, autoincrement=False),
                    sa.Column("name", sa.String(200), nullable=False),
                    sa.Column("industry", sa.String(100)),
                    sa.Column("city", sa.String(100)),
                    sa.Column("owner_id", sa.BigInteger, nullable=False))
    op.create_table("opportunities_view",
                    sa.Column("opportunity_id", sa.BigInteger, primary_key=True, autoincrement=False),
                    sa.Column("customer_id", sa.BigInteger, nullable=False),
                    sa.Column("owner_id", sa.BigInteger, nullable=False),
                    sa.Column("stage", sa.String(20), nullable=False),
                    sa.Column("amount", sa.Numeric(14, 2), nullable=False),
                    sa.Column("currency", sa.String(3), nullable=False, server_default="TND"),
                    sa.Column("last_event_at", sa.DateTime(timezone=True), nullable=False))
    op.create_index("idx_opp_view_stage", "opportunities_view", ["stage"])
    op.create_table("leads_view",
                    sa.Column("lead_id", sa.BigInteger, primary_key=True, autoincrement=False),
                    sa.Column("owner_id", sa.BigInteger, nullable=False),
                    sa.Column("source", sa.String(20), nullable=False),
                    sa.Column("created_at", sa.DateTime(timezone=True), nullable=False))
    op.create_table("tasks_due_view",
                    sa.Column("activity_id", sa.BigInteger, primary_key=True, autoincrement=False),
                    sa.Column("assignee_id", sa.BigInteger, nullable=False),
                    sa.Column("due_at", sa.DateTime(timezone=True)))


def downgrade() -> None:
    for table in ("tasks_due_view", "leads_view", "opportunities_view", "customers_view", "users_view"):
        op.drop_table(table)
