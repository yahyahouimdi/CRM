"""Validation des JWT RS256 émis par auth-service (défense en profondeur avec Istio).

Les clés publiques sont lues sur le JWKS d'auth-service via Dapr service invocation, puis
mises en cache par PyJWKClient.
"""
from __future__ import annotations

from dataclasses import dataclass
from functools import lru_cache

import jwt
from fastapi import Depends, HTTPException
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

from app.core.config import get_settings

_bearer = HTTPBearer(auto_error=False)


@dataclass(frozen=True)
class CurrentUser:
    id: int
    name: str
    roles: tuple[str, ...]

    def has_any_role(self, *roles: str) -> bool:
        return any(r in self.roles for r in roles)


@lru_cache
def _jwks_client() -> jwt.PyJWKClient:
    return jwt.PyJWKClient(get_settings().jwt_jwks_uri, cache_keys=True, lifespan=300, timeout=5)


def decode_token(token: str) -> CurrentUser:
    settings = get_settings()
    try:
        key = _jwks_client().get_signing_key_from_jwt(token)
        claims = jwt.decode(token, key.key, algorithms=["RS256"], audience=settings.jwt_audience,
                            issuer=settings.jwt_issuer)
    except jwt.PyJWTError as exc:
        raise HTTPException(401, "Jeton invalide ou expiré", headers={"WWW-Authenticate": "Bearer"}) from exc
    return CurrentUser(id=int(claims["sub"]), name=claims.get("name", ""), roles=tuple(claims.get("roles", [])))


def get_current_user(credentials: HTTPAuthorizationCredentials | None = Depends(_bearer)) -> CurrentUser:
    if credentials is None:
        raise HTTPException(401, "Authentification requise", headers={"WWW-Authenticate": "Bearer"})
    return decode_token(credentials.credentials)


def require_roles(*roles: str):
    def checker(user: CurrentUser = Depends(get_current_user)) -> CurrentUser:
        if not user.has_any_role(*roles):
            raise HTTPException(403, "Rôle requis : " + " ou ".join(roles))
        return user
    return checker
