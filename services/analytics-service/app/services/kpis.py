"""Calcul des KPIs du tableau de bord commercial."""
from __future__ import annotations

from datetime import UTC, datetime
from decimal import Decimal

from sqlalchemy import case, func, select
from sqlalchemy.orm import Session

from app.models.entities import CustomerView, LeadView, OpportunityView, TaskDueView, UserView

STAGES = ["NEW", "QUALIFIED", "PROPOSAL", "NEGOTIATION", "WON", "LOST"]
OPEN_STAGES = STAGES[:4]


def _num(value) -> float:
    return float(value or Decimal(0))


def compute_dashboard(s: Session) -> dict:
    by_stage_rows = s.execute(select(OpportunityView.stage, func.count(), func.sum(OpportunityView.amount))
                              .group_by(OpportunityView.stage)).all()
    by_stage = {stage: {"stage": stage, "count": 0, "amount": 0.0} for stage in STAGES}
    for stage, count, amount in by_stage_rows:
        by_stage[stage] = {"stage": stage, "count": count, "amount": _num(amount)}

    won, lost = by_stage["WON"], by_stage["LOST"]
    closed = won["count"] + lost["count"]

    won_case = case((OpportunityView.stage == "WON", 1), else_=0)
    won_amount_case = case((OpportunityView.stage == "WON", OpportunityView.amount), else_=0)
    open_case = case((OpportunityView.stage.in_(OPEN_STAGES), 1), else_=0)
    opp_by_owner = {row.owner_id: row for row in s.execute(
        select(OpportunityView.owner_id, func.sum(won_case).label("won"), func.sum(won_amount_case).label("won_amount"),
               func.sum(open_case).label("open")).group_by(OpportunityView.owner_id))}
    leads_by_owner = dict(s.execute(select(LeadView.owner_id, func.count()).group_by(LeadView.owner_id)).all())
    tasks_by_owner = dict(s.execute(select(TaskDueView.assignee_id, func.count())
                                    .group_by(TaskDueView.assignee_id)).all())
    names = dict(s.execute(select(UserView.user_id, UserView.full_name)).all())

    owners = sorted(set(opp_by_owner) | set(leads_by_owner) | set(tasks_by_owner))
    activity = [{
        "ownerId": owner,
        "ownerName": names.get(owner, f"Utilisateur {owner}"),
        "leads": leads_by_owner.get(owner, 0),
        "openOpportunities": int(opp_by_owner[owner].open or 0) if owner in opp_by_owner else 0,
        "opportunitiesWon": int(opp_by_owner[owner].won or 0) if owner in opp_by_owner else 0,
        "wonAmount": _num(opp_by_owner[owner].won_amount) if owner in opp_by_owner else 0.0,
        "tasksDue": tasks_by_owner.get(owner, 0),
    } for owner in owners]

    return {
        "wonRevenue": won["amount"],
        "wonCount": won["count"],
        "lostCount": lost["count"],
        "conversionRate": round(won["count"] / closed, 4) if closed else 0.0,
        "openPipelineAmount": sum(by_stage[st]["amount"] for st in OPEN_STAGES),
        "opportunitiesByStage": [by_stage[st] for st in STAGES],
        "activityByOwner": activity,
        "customersCount": s.scalar(select(func.count()).select_from(CustomerView)) or 0,
        "leadsCount": s.scalar(select(func.count()).select_from(LeadView)) or 0,
        "currency": "TND",
        "generatedAt": datetime.now(UTC).isoformat(),
    }
