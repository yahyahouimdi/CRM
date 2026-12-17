"""DTO (schémas Pydantic) de l'API activity-service."""
from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

ActivityType = Literal["TASK", "CALL", "MEETING", "NOTE"]


class ActivityCreate(BaseModel):
    type: ActivityType
    subject: str = Field(min_length=1, max_length=200)
    description: str | None = Field(default=None, max_length=5000)
    due_at: datetime | None = Field(default=None, alias="dueAt")
    customer_id: int | None = Field(default=None, alias="customerId")
    opportunity_id: int | None = Field(default=None, alias="opportunityId")
    owner_id: int | None = Field(default=None, alias="ownerId")

    model_config = ConfigDict(populate_by_name=True)


class ActivityUpdate(BaseModel):
    subject: str | None = Field(default=None, min_length=1, max_length=200)
    description: str | None = Field(default=None, max_length=5000)
    due_at: datetime | None = Field(default=None, alias="dueAt")

    model_config = ConfigDict(populate_by_name=True)


class ActivityOut(BaseModel):
    id: int
    type: str
    subject: str
    description: str | None
    due_at: datetime | None = Field(serialization_alias="dueAt")
    completed: bool
    completed_at: datetime | None = Field(serialization_alias="completedAt")
    customer_id: int | None = Field(serialization_alias="customerId")
    opportunity_id: int | None = Field(serialization_alias="opportunityId")
    owner_id: int = Field(serialization_alias="ownerId")
    created_at: datetime = Field(serialization_alias="createdAt")

    model_config = ConfigDict(from_attributes=True)
