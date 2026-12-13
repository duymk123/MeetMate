"""Xác minh JWT Keycloak (RS256, issuer, audience, exp) như service Java (mục 9.7 COMMON-ARCHITECTURE).

Token người dùng thành Actor với đúng một business role USER hoặc ADMIN. Token client_credentials có azp trong
internal_clients thành ServiceCaller với role SVC_*, chỉ dùng cho /internal/**. Không đọc danh tính từ header khác.
"""
import re
import uuid
from dataclasses import dataclass
from typing import Annotated

import jwt
from fastapi import Depends, HTTPException, Request
from jwt import PyJWKClient

from app.config import Settings, get_settings

BUSINESS_ROLES = {"USER", "ADMIN"}
UUID_PATTERN = re.compile(r"^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$")


@dataclass(frozen=True)
class Actor:
    user_id: uuid.UUID
    role: str
    email: str | None


@dataclass(frozen=True)
class ServiceCaller:
    client_id: str
    role: str


def _unauthorized() -> HTTPException:
    return HTTPException(401, "Authentication required", headers={"WWW-Authenticate": "Bearer"})


def _forbidden() -> HTTPException:
    return HTTPException(403, "Access denied")


_jwk_clients: dict[str, PyJWKClient] = {}


def _jwk_client(uri: str) -> PyJWKClient:
    if uri not in _jwk_clients:
        _jwk_clients[uri] = PyJWKClient(uri, cache_keys=True, lifespan=300, timeout=5)
    return _jwk_clients[uri]


def _roles(claims: dict, path: str) -> set[str]:
    node: object = claims
    for part in path.split("."):
        node = node.get(part) if isinstance(node, dict) else None
    if isinstance(node, str):
        return {node}
    if isinstance(node, list):
        return {item for item in node if isinstance(item, str)}
    return set()


def principal_from_claims(claims: dict, settings: Settings) -> Actor | ServiceCaller:
    client_id = claims.get("azp")
    if isinstance(client_id, str) and client_id in settings.internal_clients:
        return ServiceCaller(client_id, settings.internal_clients[client_id])
    roles = _roles(claims, settings.meetmate_role_claim) & BUSINESS_ROLES
    subject = claims.get("sub")
    if len(roles) != 1 or not isinstance(subject, str) or not UUID_PATTERN.match(subject):
        raise _unauthorized()
    email = claims.get("email") if claims.get("email_verified") is True else None
    return Actor(uuid.UUID(subject), roles.pop(), email)


def decode_token(token: str, settings: Settings) -> dict:
    try:
        key = _jwk_client(settings.keycloak_jwk_set_uri).get_signing_key_from_jwt(token)
        options = {"require": ["exp", "iat", "sub"], "verify_aud": bool(settings.meetmate_jwt_audience)}
        return jwt.decode(token, key.key, algorithms=["RS256"], issuer=settings.keycloak_issuer,
                          audience=settings.meetmate_jwt_audience or None, options=options, leeway=30)
    except (jwt.PyJWTError, jwt.PyJWKClientError):
        raise _unauthorized() from None


def authenticate(request: Request, settings: Annotated[Settings, Depends(get_settings)]) -> Actor | ServiceCaller:
    header = request.headers.get("Authorization", "")
    scheme, _, token = header.partition(" ")
    if scheme.lower() != "bearer" or not token:
        raise _unauthorized()
    return principal_from_claims(decode_token(token, settings), settings)


Principal = Annotated[Actor | ServiceCaller, Depends(authenticate)]


def current_actor(principal: Principal) -> Actor:
    """Endpoint công khai: người dùng USER hoặc ADMIN."""
    if not isinstance(principal, Actor):
        raise _forbidden()
    return principal


def require_admin(actor: Annotated[Actor, Depends(current_actor)]) -> Actor:
    if actor.role != "ADMIN":
        raise _forbidden()
    return actor


def require_service(*roles: str):
    """Endpoint /internal/**: chỉ service có role trong x-allowed-callers."""

    def dependency(principal: Principal) -> ServiceCaller:
        if not isinstance(principal, ServiceCaller) or principal.role not in roles:
            raise _forbidden()
        return principal

    return dependency
