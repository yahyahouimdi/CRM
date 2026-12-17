"""Vues locales d'analytics-service, construites UNIQUEMENT à partir des événements.

analytics-service n'accède à aucune autre base : c'est une copie dénormalisée, orientée
lecture (CQRS), reconstructible en rejouant les topics Kafka.
"""
from __future__ import annotations

from datetime import UTC, datetime
from decimal import Decimal

from sqlalchemy import BigInteger, DateTime, Numeric, String
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base


def utcnow() -> datetime:
    return datetime.now(UTC)


class UserView(Base):
    __tablename__ = "users_view"
    user_id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=False)
    full_name: Mapped[str] = mapped_column(String(120))
    role: Mapped[str] = mapped_column(String(20))


class CustomerView(Base):
    __tablename__ = "customers_view"
    customer_id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=False)
    name: Mapped[str] = mapped_column(String(200))
    industry: Mapped[str | None] = mapped_column(String(100))
    city: Mapped[str | None] = mapped_column(String(100))
    owner_id: Mapped[int] = mapped_column(BigInteger)


class OpportunityView(Base):
    __tablename__ = "opportunities_view"
    opportunity_id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=False)
    customer_id: Mapped[int] = mapped_column(BigInteger)
    owner_id: Mapped[int] = mapped_column(BigInteger)
    stage: Mapped[str] = mapped_column(String(20))
    amount: Mapped[Decimal] = mapped_column(Numeric(14, 2))
    currency: Mapped[str] = mapped_column(String(3), default="TND")
    last_event_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class LeadView(Base):
    __tablename__ = "leads_view"
    lead_id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=False)
    owner_id: Mapped[int] = mapped_column(BigInteger)
    source: Mapped[str] = mapped_column(String(20))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class TaskDueView(Base):
    __tablename__ = "tasks_due_view"
    activity_id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=False)
    assignee_id: Mapped[int] = mapped_column(BigInteger)
    due_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
