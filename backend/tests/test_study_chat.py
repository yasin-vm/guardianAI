import json
import logging
from typing import Any

import httpx
import pytest
from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.core.config import settings
from app.core.security import create_access_token
from app.db.models import AgeGroup, SystemConfig, SystemLogAndConfig, User, UserRole
from app.services import ai_engine


def _family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_response = client.post(
        "/auth/register",
        json={
            "name": f"Study Parent {suffix}",
            "email": f"study_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Study Family {suffix}",
        },
    )
    child_response = client.post(
        "/auth/register",
        json={
            "name": f"Study Child {suffix}",
            "email": f"study_child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert parent_response.status_code == 201, parent_response.text
    assert child_response.status_code == 201, child_response.text
    parent = parent_response.json()
    child = child_response.json()
    parent_headers = {"Authorization": f"Bearer {parent['access_token']}"}
    child_headers = {"Authorization": f"Bearer {child['access_token']}"}
    pairing_code = client.post(
        "/family/pairing-code", headers=parent_headers
    ).json()["pairing_code"]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": pairing_code, "device_name": "Study device"},
        headers=child_headers,
    )
    assert paired.status_code == 201, paired.text
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
        "child_id": child["user"]["id"],
        "child_name": child["user"]["name"],
        "parent_name": parent["user"]["name"],
        "child_email": child["user"]["email"],
    }


def _admin_headers(session: Session) -> dict[str, str]:
    admin = User(
        role=UserRole.ADMIN,
        name="Study Admin",
        email="study-admin@example.com",
        password_hash="not-used",
    )
    session.add(admin)
    session.commit()
    session.refresh(admin)
    assert admin.id is not None
    token = create_access_token(
        user_id=admin.id, role=admin.role, family_id=admin.family_id
    )
    return {"Authorization": f"Bearer {token}"}


def _install_gemini_mock(
    monkeypatch: pytest.MonkeyPatch,
    captured_payloads: list[dict[str, Any]],
    reply: str = "What do you notice about the two sides?",
) -> None:
    class FakeResponse:
        def raise_for_status(self) -> None:
            return None

        def json(self) -> dict[str, Any]:
            return {
                "candidates": [
                    {"content": {"parts": [{"text": reply}]}}
                ]
            }

    class FakeClient:
        def __init__(self, *, timeout: float) -> None:
            assert timeout == 12.0

        def __enter__(self) -> "FakeClient":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def post(
            self,
            _url: str,
            *,
            headers: dict[str, str],
            json: dict[str, Any],
        ) -> FakeResponse:
            assert headers["x-goog-api-key"] == "test-gemini-key"
            captured_payloads.append(json)
            return FakeResponse()

    monkeypatch.setattr(settings, "gemini_api_key", "test-gemini-key")
    monkeypatch.setattr(ai_engine.httpx, "Client", FakeClient)


@pytest.mark.parametrize("message", ["hi", "hello"])
def test_study_chat_greetings_return_one_short_sentence_without_gemini(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
    message: str,
) -> None:
    family = _family(client, f"greeting-{message}")
    captured_payloads: list[dict[str, Any]] = []
    _install_gemini_mock(monkeypatch, captured_payloads)

    response = client.post(
        "/ai/study-chat/my",
        json={"message": message},
        headers=family["child_headers"],
    )

    assert response.status_code == 200
    result = response.json()
    assert sum(result["reply"].count(mark) for mark in ".!?") == 1
    assert result["ai_source"] == "rule_fallback"
    assert captured_payloads == []


def test_study_chat_is_child_only_for_parent_and_admin(
    client: TestClient,
    session: Session,
) -> None:
    family = _family(client, "roles")
    admin_headers = _admin_headers(session)
    for headers in (family["parent_headers"], admin_headers):
        response = client.post(
            "/ai/study-chat/my",
            json={"message": "Help me with homework"},
            headers=headers,
        )
        assert response.status_code == 403


def test_study_chat_scrubs_message_and_history_and_logs_metadata_only(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "privacy")
    captured_payloads: list[dict[str, Any]] = []
    _install_gemini_mock(monkeypatch, captured_payloads)

    response = client.post(
        "/ai/study-chat/my",
        json={
            "message": (
                f"Solve 2 + 2, {family['parent_name']}; "
                f"email {family['child_email']}"
            ),
            "history": [
                {"role": "user", "text": f"I'm {family['child_name']}"},
                {"role": "assistant", "text": f"Hi {family['child_name']}"},
            ],
        },
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    assert response.json()["ai_source"] == "gemini"
    sent_text = json.dumps(captured_payloads)
    assert "[name]" in sent_text
    assert "[email]" in sent_text
    assert family["parent_name"] not in sent_text
    assert family["child_name"] not in sent_text
    assert family["child_email"] not in sent_text
    assert captured_payloads[0]["contents"][0]["parts"][0]["text"] == (
        f"I'm [name]"
    )

    glassbox = client.get(
        "/ai/glassbox/my",
        headers=family["child_headers"],
    )
    assert glassbox.status_code == 200
    logged_payload = glassbox.json()[0]["payload"]
    assert set(logged_payload) == {
        "task",
        "age_group",
        "hint_level",
        "pii_scrubbed",
        "length_bucket",
        "model",
    }
    assert logged_payload == {
        "task": "child_study_chat",
        "age_group": "PRETEEN_11_14",
        "hint_level": 1,
        "pii_scrubbed": True,
        "length_bucket": "51-150",
        "model": settings.gemini_model,
    }
    assert family["child_name"] not in json.dumps(glassbox.json())
    logs = session.exec(
        select(SystemLogAndConfig).where(
            SystemLogAndConfig.event_type == "GEMINI_REQUEST"
        )
    ).all()
    assert len(logs) == 1
    assert family["child_name"] not in (logs[0].details or "")
    assert family["child_email"] not in (logs[0].details or "")


@pytest.mark.parametrize(
    ("hint_level", "tutor_mode", "next_hint_level", "prompt_fragment"),
    [
        (1, "hint_first", 2, "Do NOT provide the final answer"),
        (2, "step_by_step", 3, "Let the student complete the final step"),
        (3, "answer_revealed", 1, "A final answer is allowed now"),
    ],
)
def test_study_chat_socratic_progression(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
    hint_level: int,
    tutor_mode: str,
    next_hint_level: int,
    prompt_fragment: str,
) -> None:
    family = _family(client, f"hint{hint_level}")
    captured_payloads: list[dict[str, Any]] = []
    _install_gemini_mock(monkeypatch, captured_payloads)

    response = client.post(
        "/ai/study-chat/my",
        json={"message": "Solve x + 2 = 5", "hint_level": hint_level},
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    result = response.json()
    assert result["tutor_mode"] == tutor_mode
    assert result["next_hint_level"] == next_hint_level
    system_instruction = captured_payloads[0]["systemInstruction"]["parts"][0]["text"]
    assert prompt_fragment in system_instruction
    assert captured_payloads[0]["generationConfig"]["maxOutputTokens"] == 256
    assert "Reply concisely in 2–4 short sentences unless the user explicitly asks for detailed steps." in system_instruction
    assert (
        "Reply in plain text only. Do NOT use LaTeX ($...$), backticks, or "
        "Markdown bold/italic symbols (** or *)."
    ) in system_instruction


@pytest.mark.parametrize(
    ("text", "expected"),
    [
        ("$x$", "x"),
        ("$+ 5$", "+ 5"),
        ("$3y + 4 = 10$", "3y + 4 = 10"),
        ("**subtract $4$**", "subtract 4"),
        ("*both*", "both"),
        ("costs $5", "costs $5"),
        ("costs $12.50", "costs $12.50"),
    ],
)
def test_study_chat_reply_strips_latex_and_markdown(
    text: str,
    expected: str,
) -> None:
    assert ai_engine._strip_latex_and_markdown(text) == expected


def test_study_chat_reply_strips_inline_backticks_and_cleans_spaces() -> None:
    assert ai_engine._strip_latex_and_markdown(
        "Use `x = 4` and then $+ 5$."
    ) == "Use x = 4 and then + 5."


def test_socratic_mode_continues_across_real_attempt_turns(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "continuation")
    captured_payloads: list[dict[str, Any]] = []
    _install_gemini_mock(monkeypatch, captured_payloads)
    history: list[dict[str, str]] = []
    turns = [
        ("Help me with 2x + 5 = 13", 1, "hint_first", 2),
        ("substract 5 from 13", 2, "step_by_step", 3),
        ("divide 8 by 2 to get 4", 3, "answer_revealed", 1),
    ]

    for message, hint_level, expected_mode, expected_next_level in turns:
        response = client.post(
            "/ai/study-chat/my",
            json={
                "message": message,
                "history": history,
                "hint_level": hint_level,
            },
            headers=family["child_headers"],
        )
        assert response.status_code == 200, response.text
        result = response.json()
        assert result["tutor_mode"] == expected_mode
        assert result["next_hint_level"] == expected_next_level
        history.extend(
            [
                {"role": "user", "text": message},
                {"role": "assistant", "text": result["reply"]},
            ]
        )

    assert len(captured_payloads) == 3


def test_recent_homework_history_keeps_socratic_mode_when_hint_level_is_one(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "historyactive")
    captured_payloads: list[dict[str, Any]] = []
    _install_gemini_mock(monkeypatch, captured_payloads)

    response = client.post(
        "/ai/study-chat/my",
        json={
            "message": "I think I should subtract five first",
            "history": [
                {"role": "user", "text": "Help me with 2x + 5 = 13"},
                {"role": "assistant", "text": "What could you try first?"},
            ],
            "hint_level": 1,
        },
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    assert response.json()["tutor_mode"] == "hint_first"
    assert response.json()["next_hint_level"] == 2


def test_study_chat_normal_curiosity_uses_direct_chat(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "curiosity")
    captured_payloads: list[dict[str, Any]] = []
    _install_gemini_mock(monkeypatch, captured_payloads)

    response = client.post(
        "/ai/study-chat/my",
        json={"message": "Why is the sky blue?"},
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    assert response.json()["tutor_mode"] == "direct_chat"
    assert response.json()["next_hint_level"] == 1
    assert "naturally and directly" in (
        captured_payloads[0]["systemInstruction"]["parts"][0]["text"]
    )


def test_study_chat_safety_support_skips_gemini(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "safety")

    def fail_if_called(*_args: object, **_kwargs: object) -> None:
        raise AssertionError("Gemini must not be called for a crisis message")

    monkeypatch.setattr(settings, "gemini_api_key", "test-gemini-key")
    monkeypatch.setattr(ai_engine.httpx, "Client", fail_if_called)
    response = client.post(
        "/ai/study-chat/my",
        json={"message": "I want to die"},
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    result = response.json()
    assert result["ai_source"] == "safety_support"
    assert result["safety_flagged"] is True
    assert "trusted adult" in result["reply"]
    assert "SOS" in result["reply"]
    assert "1098" in result["reply"]
    assert "14416" in result["reply"]


def test_iso_date_alone_uses_direct_chat_not_homework(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "isodate")
    captured_payloads: list[dict[str, Any]] = []
    _install_gemini_mock(monkeypatch, captured_payloads)

    response = client.post(
        "/ai/study-chat/my",
        json={"message": "2026-12-26"},
        headers=family["child_headers"],
    )

    assert response.status_code == 200, response.text
    assert response.json()["tutor_mode"] == "direct_chat"


@pytest.mark.parametrize(
    ("age_group", "expected_instruction"),
    [
        (AgeGroup.KIDS_6_10, "short sentences"),
        (AgeGroup.PRETEEN_11_14, "Celebrate effort"),
        (AgeGroup.TEEN_15_17, "exam-preparation"),
    ],
)
def test_study_chat_uses_age_appropriate_system_instruction(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
    age_group: AgeGroup,
    expected_instruction: str,
) -> None:
    family = _family(client, f"age{age_group.value.lower()}")
    child = session.get(User, family["child_id"])
    assert child is not None
    child.age_group = age_group
    session.add(child)
    session.commit()
    captured_payloads: list[dict[str, Any]] = []
    _install_gemini_mock(monkeypatch, captured_payloads)

    response = client.post(
        "/ai/study-chat/my",
        json={"message": "What is the tallest mountain?"},
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    system_instruction = captured_payloads[0]["systemInstruction"]["parts"][0]["text"]
    assert expected_instruction in system_instruction
    assert "under about 150 words" in system_instruction
    assert "Refuse unsafe or inappropriate requests kindly" in system_instruction


def test_study_chat_falls_back_without_key_when_disabled_and_on_gemini_error(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "fallback")
    url = "/ai/study-chat/my"
    payload = {"message": "Solve 2 + 2"}
    headers = family["child_headers"]

    monkeypatch.setattr(settings, "gemini_api_key", "")
    response = client.post(url, json=payload, headers=headers)
    assert response.status_code == 200
    assert response.json()["ai_source"] == "rule_fallback"
    assert response.json()["tutor_mode"] == "hint_first"
    assert "question asking you to find" in response.json()["reply"]

    session.add(SystemConfig(key="ai_engine_enabled", value="false"))
    session.commit()
    monkeypatch.setattr(settings, "gemini_api_key", "test-gemini-key")
    response = client.post(url, json=payload, headers=headers)
    assert response.status_code == 200
    assert response.json()["ai_source"] == "rule_fallback"

    config = session.get(SystemConfig, "ai_engine_enabled")
    assert config is not None
    config.value = "true"
    session.add(config)
    session.commit()

    class FailingClient:
        def __init__(self, *, timeout: float) -> None:
            assert timeout == 12.0

        def __enter__(self) -> "FailingClient":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def post(self, *_args: object, **_kwargs: object) -> None:
            raise httpx.TimeoutException("timed out")

    monkeypatch.setattr(ai_engine.httpx, "Client", FailingClient)
    response = client.post(url, json=payload, headers=headers)
    assert response.status_code == 200
    assert response.json()["ai_source"] == "rule_fallback"
    assert response.json()["tutor_mode"] == "hint_first"
    assert "question asking you to find" in response.json()["reply"]


@pytest.mark.parametrize(
    ("failure_kind", "expected_log_field"),
    [
        ("status", "status_code=503"),
        ("exception", "exception=TimeoutException"),
    ],
)
def test_gemini_failure_logs_safe_metadata_and_returns_helpful_fallback(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
    caplog: pytest.LogCaptureFixture,
    failure_kind: str,
    expected_log_field: str,
) -> None:
    family = _family(client, f"safeerror{failure_kind}")
    api_key = "secret-gemini-api-key"
    raw_message = (
        f"substract 5 from 13, {family['parent_name']} private-message-token"
    )
    scrubbed_message = (
        "substract 5 from 13, [name] private-message-token"
    )
    monkeypatch.setattr(settings, "gemini_api_key", api_key)
    caplog.set_level(logging.WARNING, logger=ai_engine.__name__)

    class FailingClient:
        def __init__(self, *, timeout: float) -> None:
            assert timeout == 12.0

        def __enter__(self) -> "FailingClient":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def post(self, *_args: object, **_kwargs: object) -> None:
            if failure_kind == "status":
                request = httpx.Request("POST", "https://example.test")
                response = httpx.Response(
                    503,
                    request=request,
                    text=f"{api_key} {raw_message} {scrubbed_message}",
                )
                raise httpx.HTTPStatusError(
                    f"{api_key} {raw_message} {scrubbed_message}",
                    request=request,
                    response=response,
                )
            raise httpx.TimeoutException(
                f"{api_key} {raw_message} {scrubbed_message}"
            )

    monkeypatch.setattr(ai_engine.httpx, "Client", FailingClient)
    response = client.post(
        "/ai/study-chat/my",
        json={
            "message": raw_message,
            "history": [
                {"role": "user", "text": "Help me with 2x + 5 = 13"},
                {"role": "assistant", "text": "What could you try first?"},
            ],
            "hint_level": 2,
        },
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    result = response.json()
    assert result["ai_source"] == "rule_fallback"
    assert result["tutor_mode"] == "step_by_step"
    assert "Nice attempt" in result["reply"]
    assert "final step for yourself" in result["reply"]

    warnings = [
        record
        for record in caplog.records
        if record.name == ai_engine.__name__ and record.levelno == logging.WARNING
    ]
    assert len(warnings) == 1
    safe_log = warnings[0].getMessage()
    assert safe_log == (
        f"task=child_study_chat {expected_log_field} model={settings.gemini_model}"
    )
    assert api_key not in caplog.text
    assert raw_message not in caplog.text
    assert scrubbed_message not in caplog.text

    gemini_logs = session.exec(
        select(SystemLogAndConfig).where(
            SystemLogAndConfig.event_type == "GEMINI_REQUEST"
        )
    ).all()
    assert len(gemini_logs) == 1
    details = gemini_logs[0].details or ""
    assert api_key not in details
    assert raw_message not in details
    assert scrubbed_message not in details


@pytest.mark.parametrize(
    "payload",
    [
        {"message": "x" * 501},
        {"message": "question", "history": [{"role": "user", "text": "x"}] * 7},
        {"message": "question", "hint_level": 0},
        {"message": "question", "hint_level": 4},
    ],
)
def test_study_chat_rejects_invalid_request_shapes(
    client: TestClient,
    payload: dict[str, Any],
) -> None:
    family = _family(client, "validation")
    response = client.post(
        "/ai/study-chat/my",
        json=payload,
        headers=family["child_headers"],
    )
    assert response.status_code == 422


def test_study_chat_greeting_with_long_history_still_skips_gemini(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "greetinglong")
    captured_payloads: list[dict[str, Any]] = []
    _install_gemini_mock(monkeypatch, captured_payloads)

    response = client.post(
        "/ai/study-chat/my",
        json={
            "message": "hi",
            "history": [
                {"role": "user", "text": "Explain fractions"},
                {"role": "assistant", "text": "A" * 650},
            ],
            "hint_level": 1,
        },
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    assert response.json()["reply"] == "Hi, what would you like to study today?"
    assert response.json()["ai_source"] == "rule_fallback"
    assert captured_payloads == []
