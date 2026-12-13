import uuid

import pytest
from fastapi import HTTPException

from app.config import Settings
from app.security import Actor, ServiceCaller, principal_from_claims

LAN = "11111111-1111-4111-8111-111111111111"
SETTINGS = Settings()


def claims(azp: str, roles: list[str]) -> dict:
    return {"sub": LAN, "azp": azp, "email": "lan@meetmate.local", "email_verified": True,
            "realm_access": {"roles": roles}}


def test_user_token_becomes_actor():
    principal = principal_from_claims(claims("meetmate-auth-service", ["default-roles-meetmate", "USER"]), SETTINGS)
    assert principal == Actor(uuid.UUID(LAN), "USER", "lan@meetmate.local")


def test_allowed_service_becomes_service_caller():
    principal = principal_from_claims(claims("meetmate-meeting-service", ["default-roles-meetmate"]), SETTINGS)
    assert principal == ServiceCaller("meetmate-meeting-service", "SVC_MEETING")


@pytest.mark.parametrize("roles", [["USER", "ADMIN"], ["offline_access"], []])
def test_token_without_exactly_one_business_role_is_rejected(roles):
    with pytest.raises(HTTPException) as error:
        principal_from_claims(claims("meetmate-auth-service", roles), SETTINGS)
    assert error.value.status_code == 401
