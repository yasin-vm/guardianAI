from typing import Any

from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.core.config import settings
from app.db.models import (
    AppRestrictionPolicy,
    ChildInstalledApp,
    User,
)
from app.routers import ai as ai_router


def _create_family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_response = client.post(
        "/auth/register",
        json={
            "name": f"Parent {suffix}",
            "email": f"parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Family {suffix}",
        },
    )
    child_response = client.post(
        "/auth/register",
        json={
            "name": f"Child {suffix}",
            "email": f"child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert parent_response.status_code == child_response.status_code == 201
    parent = parent_response.json()
    child = child_response.json()
    parent_headers = {"Authorization": f"Bearer {parent['access_token']}"}
    child_headers = {"Authorization": f"Bearer {child['access_token']}"}
    pairing_code = client.post(
        "/family/pairing-code",
        headers=parent_headers,
    ).json()["pairing_code"]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": pairing_code, "device_name": "Rule proposal device"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent_headers": parent_headers,
        "child_id": child["user"]["id"],
    }


def _install_catalog(
    session: Session,
    family_id: int,
    child_id: int,
) -> None:
    session.add_all(
        [
            ChildInstalledApp(
                family_id=family_id,
                child_user_id=child_id,
                package_name="com.example.video",
                app_name="YouTube",
                category="entertainment",
            ),
            ChildInstalledApp(
                family_id=family_id,
                child_user_id=child_id,
                package_name="com.example.calculator",
                app_name="Calculator",
                category="productivity",
            ),
            ChildInstalledApp(
                family_id=family_id,
                child_user_id=child_id,
                package_name="com.example.whatsapp",
                app_name="WhatsApp",
                category="communication",
            ),
        ]
    )
    session.commit()


def _approved_intent_rules() -> list[dict[str, Any]]:
    return [
        {
            "action": "BLOCK_APP",
            "package_name": "com.example.video",
            "app_name": "YouTube",
            "label": "Block YouTube",
            "reason": "Reduce entertainment during study time.",
        },
        {
            "action": "ALLOW_APP",
            "package_name": "com.example.calculator",
            "app_name": "Calculator",
            "label": "Keep Calculator",
            "reason": "Keep school tools available.",
        },
        {
            "action": "ALLOW_APP",
            "package_name": "com.example.whatsapp",
            "app_name": "WhatsApp",
            "label": "Keep WhatsApp",
            "reason": "Keep school notes available.",
        },
    ]


def test_parent_ask_proposes_multiple_rules_without_mutating_policies(
    client: TestClient,
    session: Session,
    monkeypatch,
) -> None:
    family = _create_family(client, "askrules")
    child = session.get(User, family["child_id"])
    assert child is not None and child.family_id is not None
    _install_catalog(session, child.family_id, family["child_id"])
    existing_policy = AppRestrictionPolicy(
        family_id=child.family_id,
        child_user_id=child.id,
        app_name="YouTube",
        package_name="com.example.video",
        time_limit_mins=45,
        is_blocked=False,
    )
    session.add(existing_policy)
    session.commit()
    before = session.exec(select(AppRestrictionPolicy)).all()
    monkeypatch.setattr(settings, "gemini_api_key", "test-key")
    monkeypatch.setattr(
        ai_router,
        "_parent_ai_rule_proposals",
        lambda *_args, **_kwargs: {
            "answer": "Draft: restrict entertainment and keep school tools.",
            "proposed_rules": _approved_intent_rules(),
        },
    )

    response = client.post(
        "/ai/parent/ask",
        json={
            "child_user_id": family["child_id"],
            "question": "Block entertainment apps, keep Calculator and WhatsApp for school notes",
            "mode": "CUSTOM",
        },
        headers=family["parent_headers"],
    )

    assert response.status_code == 200, response.text
    body = response.json()
    assert [rule["action"] for rule in body["proposed_rules"]] == [
        "BLOCK_APP",
        "ALLOW_APP",
        "ALLOW_APP",
    ]
    assert [rule["app_name"] for rule in body["proposed_rules"]] == [
        "YouTube",
        "Calculator",
        "WhatsApp",
    ]
    session.expire_all()
    after = session.exec(select(AppRestrictionPolicy)).all()
    assert [
        (rule.package_name, rule.is_blocked, rule.time_limit_mins)
        for rule in after
    ] == [
        (rule.package_name, rule.is_blocked, rule.time_limit_mins)
        for rule in before
    ]


def test_parent_ask_drops_hallucinated_packages(
    client: TestClient,
    session: Session,
    monkeypatch,
) -> None:
    family = _create_family(client, "askhallucination")
    child = session.get(User, family["child_id"])
    assert child is not None and child.family_id is not None
    _install_catalog(session, child.family_id, family["child_id"])
    monkeypatch.setattr(settings, "gemini_api_key", "test-key")
    monkeypatch.setattr(
        ai_router,
        "_parent_ai_rule_proposals",
        lambda *_args, **_kwargs: {
            "answer": "Review these options.",
            "proposed_rules": [
                *_approved_intent_rules()[:1],
                {
                    "action": "BLOCK_APP",
                    "package_name": "com.fake.not-installed",
                    "app_name": "Invented App",
                    "label": "Block Invented App",
                    "reason": "Not in the child's installed app list.",
                },
            ],
        },
    )

    response = client.post(
        "/ai/parent/ask",
        json={
            "child_user_id": family["child_id"],
            "question": "Block entertainment apps",
            "mode": "CUSTOM",
        },
        headers=family["parent_headers"],
    )

    assert response.status_code == 200, response.text
    assert [rule["package_name"] for rule in response.json()["proposed_rules"]] == [
        "com.example.video"
    ]


def test_parent_ask_has_deterministic_rule_fallback_without_gemini(
    client: TestClient,
    session: Session,
    monkeypatch,
) -> None:
    family = _create_family(client, "askfallback")
    child = session.get(User, family["child_id"])
    assert child is not None and child.family_id is not None
    _install_catalog(session, child.family_id, family["child_id"])
    monkeypatch.setattr(settings, "gemini_api_key", "")

    response = client.post(
        "/ai/parent/ask",
        json={
            "child_user_id": family["child_id"],
            "question": "Block entertainment apps, keep Calculator and WhatsApp for school notes",
            "mode": "CUSTOM",
        },
        headers=family["parent_headers"],
    )

    assert response.status_code == 200, response.text
    body = response.json()
    assert body["source"] == "fallback"
    assert [rule["app_name"] for rule in body["proposed_rules"]] == [
        "YouTube",
        "Calculator",
        "WhatsApp",
    ]
    assert session.exec(select(AppRestrictionPolicy)).all() == []


def test_parent_ask_fallback_blocks_catalog_game_for_singular_game_intent(
    client: TestClient,
    session: Session,
    monkeypatch,
) -> None:
    family = _create_family(client, "askgamefallback")
    child = session.get(User, family["child_id"])
    assert child is not None and child.family_id is not None
    session.add(
        ChildInstalledApp(
            family_id=child.family_id,
            child_user_id=child.id,
            package_name="com.example.puzzle",
            app_name="Puzzle Game",
            category="game",
        )
    )
    session.commit()
    monkeypatch.setattr(settings, "gemini_api_key", "")

    response = client.post(
        "/ai/parent/ask",
        json={
            "child_user_id": family["child_id"],
            "question": "he is playing game, block those app",
            "mode": "CUSTOM",
        },
        headers=family["parent_headers"],
    )

    assert response.status_code == 200, response.text
    body = response.json()
    assert body["source"] == "fallback"
    assert [
        (rule["action"], rule["package_name"])
        for rule in body["proposed_rules"]
    ] == [("BLOCK_APP", "com.example.puzzle")]
    assert session.exec(select(AppRestrictionPolicy)).all() == []
