import base64
import json
from typing import Any
import pytest
from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.core.config import settings
from app.core.security import create_access_token
from app.db.models import SystemConfig, SystemLogAndConfig, User, UserRole
from app.services import ai_engine


def _family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_response = client.post(
        "/auth/register",
        json={
            "name": f"Image Parent {suffix}",
            "email": f"image_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Image Family {suffix}",
        },
    )
    child_response = client.post(
        "/auth/register",
        json={
            "name": f"Image Child {suffix}",
            "email": f"image_child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert parent_response.status_code == 201
    assert child_response.status_code == 201
    parent = parent_response.json()
    child = child_response.json()
    parent_headers = {"Authorization": f"Bearer {parent['access_token']}"}
    child_headers = {"Authorization": f"Bearer {child['access_token']}"}
    code = client.post("/family/pairing-code", headers=parent_headers).json()[
        "pairing_code"
    ]
    assert client.post(
        "/family/pair",
        json={"pairing_code": code, "device_name": "Study device"},
        headers=child_headers,
    ).status_code == 201
    return {
        "child_headers": child_headers,
        "parent_headers": parent_headers,
        "child_id": child["user"]["id"],
    }


def _admin_headers(session: Session) -> dict[str, str]:
    admin = User(
        role=UserRole.ADMIN,
        name="Image Admin",
        email="image-admin@example.com",
        password_hash="test-hash",
    )
    session.add(admin)
    session.commit()
    session.refresh(admin)
    assert admin.id is not None
    token = create_access_token(
        user_id=admin.id,
        role=admin.role,
        family_id=admin.family_id,
    )
    return {"Authorization": f"Bearer {token}"}


def _payload(image: bytes = b"\xff\xd8\xffjpeg-data") -> dict[str, str]:
    return {
        "mime_type": "image/jpeg",
        "image_base64": base64.b64encode(image).decode("ascii"),
    }


def test_study_buddy_image_uses_vision_without_persisting_image(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "vision")
    sent: list[dict[str, Any]] = []

    class FakeResponse:
        def raise_for_status(self) -> None:
            return None

        def json(self) -> dict[str, Any]:
            return {
                "candidates": [
                    {"content": {"parts": [{"text": "1. Compare the two angles. Try subtracting the smaller one first."}]}}
                ]
            }

    class FakeClient:
        def __init__(self, *, timeout: float) -> None:
            assert timeout == 20.0

        def __enter__(self) -> "FakeClient":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def post(self, _url: str, *, headers: dict[str, str], json: dict[str, Any]):
            assert headers["x-goog-api-key"] == "image-test-key"
            sent.append(json)
            return FakeResponse()

    monkeypatch.setattr(settings, "gemini_api_key", "image-test-key")
    monkeypatch.setattr(ai_engine.httpx, "Client", FakeClient)
    image = b"\xff\xd8\xfftemporary-homework-image"
    response = client.post(
        "/ai/study-buddy/image",
        json={
            **_payload(image),
            "prompt": "What does this diagram show?",
        },
        headers=family["child_headers"],
    )

    assert response.status_code == 200
    assert "Try subtracting" in response.json()["reply"]
    parts = sent[0]["contents"][0]["parts"]
    image_part = next(part["inline_data"] for part in parts if "inline_data" in part)
    assert image_part == {
        "mime_type": "image/jpeg",
        "data": base64.b64encode(image).decode("ascii"),
    }
    assert "complete answer dump" in parts[0]["text"]
    assert "Child's question: What does this diagram show?" in parts[0]["text"]
    log_rows = session.exec(
        select(SystemLogAndConfig).where(
            SystemLogAndConfig.event_type == "GEMINI_REQUEST"
        )
    ).all()
    assert len(log_rows) == 1
    assert base64.b64encode(image).decode("ascii") not in log_rows[0].details
    metadata = json.loads(log_rows[0].details or "")["payload"]
    assert metadata["image_stored"] is False
    assert metadata["task"] == "study_buddy_image"


def test_study_buddy_image_is_child_only(
    client: TestClient,
    session: Session,
) -> None:
    family = _family(client, "roles")
    admin_headers = _admin_headers(session)
    for headers in (family["parent_headers"], admin_headers):
        response = client.post(
            "/ai/study-buddy/image",
            json=_payload(),
            headers=headers,
        )
        assert response.status_code == 403


def test_study_buddy_image_respects_admin_ai_disable(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "disabled")
    session.add(SystemConfig(key="ai_engine_enabled", value="false"))
    session.commit()
    monkeypatch.setattr(settings, "gemini_api_key", "image-test-key")

    response = client.post(
        "/ai/study-buddy/image",
        json=_payload(),
        headers=family["child_headers"],
    )

    assert response.status_code == 503
    assert response.json()["detail"] == "AI disabled"


@pytest.mark.parametrize(
    ("payload", "expected_status"),
    [
        ({"mime_type": "image/png", "image_base64": "aW1hZ2U="}, 422),
        ({"mime_type": "image/jpeg", "image_base64": "not-base64!"}, 422),
    ],
)
def test_study_buddy_image_rejects_bad_mime_and_encoding(
    client: TestClient,
    payload: dict[str, str],
    expected_status: int,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    safe_mime = payload["mime_type"].replace("/", "-")
    family = _family(client, f"invalid-{expected_status}-{safe_mime}")
    monkeypatch.setattr(settings, "gemini_api_key", "image-test-key")

    response = client.post(
        "/ai/study-buddy/image",
        json=payload,
        headers=family["child_headers"],
    )

    assert response.status_code == expected_status


def test_study_buddy_image_rejects_non_jpeg_content(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "wrongimage")
    monkeypatch.setattr(settings, "gemini_api_key", "image-test-key")
    response = client.post(
        "/ai/study-buddy/image",
        json=_payload(b"not-a-jpeg"),
        headers=family["child_headers"],
    )

    assert response.status_code == 415


def test_study_buddy_image_rejects_images_over_two_megabytes(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "oversize")
    monkeypatch.setattr(settings, "gemini_api_key", "image-test-key")
    oversized = b"\xff\xd8\xff" + b"x" * (2 * 1024 * 1024 - 2)

    response = client.post(
        "/ai/study-buddy/image",
        json=_payload(oversized),
        headers=family["child_headers"],
    )

    assert response.status_code == 413
