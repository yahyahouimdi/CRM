"""API REST /api/v1/activities."""
from __future__ import annotations

from fastapi import APIRouter, Depends, Query, Response
from sqlalchemy.orm import Session

from app.core.db import get_session
from app.core.security import CurrentUser, get_current_user
from app.models.schemas import ActivityCreate, ActivityOut, ActivityUpdate
from app.services import activities as service

router = APIRouter(prefix="/api/v1/activities", tags=["Activités"])


def _out(activity) -> dict:
    return ActivityOut.model_validate(activity).model_dump(by_alias=True)


@router.get("", summary="Liste filtrable (commercial, client, opportunité, statut)")
def list_activities(ownerId: int | None = None, customerId: int | None = None,  # noqa: N803
                    opportunityId: int | None = None, completed: bool | None = None,  # noqa: N803
                    page: int = Query(0, ge=0), size: int = Query(50, ge=1, le=200),
                    session: Session = Depends(get_session), _: CurrentUser = Depends(get_current_user)):
    return [_out(a) for a in service.list_activities(session, ownerId, customerId, opportunityId,
                                                                completed, page, size)]


@router.get("/{activity_id}")
def get_activity(activity_id: int, session: Session = Depends(get_session),
                 _: CurrentUser = Depends(get_current_user)):
    return _out(service.get_activity(session, activity_id))


@router.post("", status_code=201)
def create_activity(body: ActivityCreate, session: Session = Depends(get_session),
                    user: CurrentUser = Depends(get_current_user)):
    return _out(service.create_activity(session, body, user))


@router.patch("/{activity_id}")
def update_activity(activity_id: int, body: ActivityUpdate, session: Session = Depends(get_session),
                    _: CurrentUser = Depends(get_current_user)):
    return _out(service.update_activity(session, activity_id, body))


@router.post("/{activity_id}/complete", summary="Marque l'activité comme terminée")
def complete_activity(activity_id: int, session: Session = Depends(get_session),
                      _: CurrentUser = Depends(get_current_user)):
    return _out(service.complete_activity(session, activity_id))


@router.delete("/{activity_id}", status_code=204)
def delete_activity(activity_id: int, session: Session = Depends(get_session),
                    _: CurrentUser = Depends(get_current_user)):
    service.delete_activity(session, activity_id)
    return Response(status_code=204)
