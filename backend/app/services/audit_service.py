"""Audit log service recording allowed and denied access attempts."""

from sqlmodel import Session

from app.db.models import AuditLog, AuditResult


def record_audit_event(
    session: Session,
    *,
    family_id: int,
    actor_user_id: int,
    child_user_id: int | None,
    action: str,
    resource: str,
    result: AuditResult,
) -> AuditLog:
    """Persist an audit_log entry for every Parent access attempt."""
    entry = AuditLog(
        family_id=family_id,
        actor_user_id=actor_user_id,
        child_user_id=child_user_id,
        action=action,
        resource=resource,
        result=result,
    )
    session.add(entry)
    session.commit()
    session.refresh(entry)
    return entry
