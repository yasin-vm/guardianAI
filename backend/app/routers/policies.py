"""Family rules endpoints; policy enforcement is independent of data consent."""

from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import delete
from sqlmodel import Session, select

from app.core.security import require_roles
from app.db.models import (
    AppRestrictionPolicy,
    AuditResult,
    ChildInstalledApp,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.services.audit_service import record_audit_event

router = APIRouter(prefix="/policies", tags=["policies"])


class PolicyWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, str_strip_whitespace=True)

    package_name: str = Field(min_length=1, max_length=255)
    app_name: str = Field(min_length=1, max_length=200)
    time_limit_mins: int | None = Field(default=None, ge=0)
    is_blocked: bool


class PolicyRead(BaseModel):
    id: int
    family_id: int
    child_user_id: int
    app_name: str
    package_name: str
    time_limit_mins: int | None
    is_blocked: bool
    updated_at: datetime


class InstalledAppWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, str_strip_whitespace=True)

    package_name: str = Field(min_length=1, max_length=255)
    app_name: str = Field(min_length=1, max_length=200)
    category: str = Field(min_length=1, max_length=50)


class InstalledAppsSyncRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    apps: list[InstalledAppWrite]


class InstalledAppsSyncResponse(BaseModel):
    synced_count: int


class ChildInstalledAppRead(BaseModel):
    package_name: str
    app_name: str
    category: str
    is_blocked: bool
    time_limit_mins: int | None


def _family_child(session: Session, parent: User, child_user_id: int) -> User:
    child = session.get(User, child_user_id)
    if (
        child is None
        or child.role != UserRole.CHILD
        or parent.family_id is None
        or child.family_id != parent.family_id
    ):
        raise HTTPException(status_code=404, detail="Child not found")
    return child


def _to_read(policy: AppRestrictionPolicy) -> PolicyRead:
    assert policy.id is not None
    return PolicyRead(
        id=policy.id,
        family_id=policy.family_id,
        child_user_id=policy.child_user_id,
        app_name=policy.app_name,
        package_name=policy.package_name,
        time_limit_mins=policy.time_limit_mins,
        is_blocked=policy.is_blocked,
        updated_at=policy.updated_at,
    )


@router.put("/my/installed-apps", response_model=InstalledAppsSyncResponse)
def sync_my_installed_apps(
    payload: InstalledAppsSyncRequest,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> InstalledAppsSyncResponse:
    """Replace the child's launchable app catalog, without usage telemetry."""
    assert current_user.id is not None and current_user.family_id is not None
    session.exec(
        delete(ChildInstalledApp).where(
            ChildInstalledApp.child_user_id == current_user.id
        )
    )

    unique_apps: dict[str, InstalledAppWrite] = {}
    for app in payload.apps:
        unique_apps[app.package_name] = app

    session.add_all(
        [
            ChildInstalledApp(
                family_id=current_user.family_id,
                child_user_id=current_user.id,
                package_name=app.package_name,
                app_name=app.app_name,
                category=app.category,
                updated_at=utcnow(),
            )
            for app in unique_apps.values()
        ]
    )
    session.commit()
    return InstalledAppsSyncResponse(synced_count=len(unique_apps))


@router.get("/my", response_model=list[PolicyRead])
def get_my_policies(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> list[PolicyRead]:
    """Return rules to the child; this route deliberately does not require consent."""
    assert current_user.id is not None
    policies = session.exec(
        select(AppRestrictionPolicy)
        .where(
            AppRestrictionPolicy.child_user_id == current_user.id,
            (AppRestrictionPolicy.is_blocked.is_(True))
            | (AppRestrictionPolicy.time_limit_mins.is_not(None)),
        )
        .order_by(AppRestrictionPolicy.app_name)
    ).all()
    return [_to_read(policy) for policy in policies]


@router.get("/{child_user_id}/apps", response_model=list[ChildInstalledAppRead])
def list_child_installed_apps(
    child_user_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> list[ChildInstalledAppRead]:
    """Return installed app names and rules; this deliberately excludes usage."""
    assert current_user.id is not None and current_user.family_id is not None
    child = session.get(User, child_user_id)
    if (
        child is None
        or child.role != UserRole.CHILD
        or child.family_id != current_user.family_id
    ):
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=child.id if child is not None else None,
            action="READ",
            resource="installed_apps",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Child not found")
    assert child.id is not None
    record_audit_event(
        session,
        family_id=current_user.family_id,
        actor_user_id=current_user.id,
        child_user_id=child.id,
        action="READ",
        resource="installed_apps",
        result=AuditResult.ALLOWED,
    )
    installed_apps = session.exec(
        select(ChildInstalledApp).where(
            ChildInstalledApp.family_id == current_user.family_id,
            ChildInstalledApp.child_user_id == child.id,
        )
    ).all()
    policies = session.exec(
        select(AppRestrictionPolicy).where(
            AppRestrictionPolicy.family_id == current_user.family_id,
            AppRestrictionPolicy.child_user_id == child.id,
        )
    ).all()
    policy_by_package = {policy.package_name: policy for policy in policies}

    result_by_package = {
        app.package_name: ChildInstalledAppRead(
            package_name=app.package_name,
            app_name=app.app_name,
            category=app.category,
            is_blocked=policy_by_package.get(app.package_name).is_blocked
            if app.package_name in policy_by_package
            else False,
            time_limit_mins=policy_by_package.get(app.package_name).time_limit_mins
            if app.package_name in policy_by_package
            else None,
        )
        for app in installed_apps
    }
    for package_name, policy in policy_by_package.items():
        if package_name not in result_by_package:
            result_by_package[package_name] = ChildInstalledAppRead(
                package_name=package_name,
                app_name=policy.app_name,
                category="other",
                is_blocked=policy.is_blocked,
                time_limit_mins=policy.time_limit_mins,
            )
    return sorted(
        result_by_package.values(),
        key=lambda app: (
            0
            if app.is_blocked
            else 1
            if app.time_limit_mins is not None
            else 2,
            app.app_name.casefold(),
            app.package_name,
        ),
    )


@router.get("/{child_user_id}", response_model=list[PolicyRead])
def list_child_policies(
    child_user_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> list[PolicyRead]:
    child = _family_child(session, current_user, child_user_id)
    assert child.id is not None
    policies = session.exec(
        select(AppRestrictionPolicy)
        .where(
            AppRestrictionPolicy.family_id == current_user.family_id,
            AppRestrictionPolicy.child_user_id == child.id,
        )
        .order_by(AppRestrictionPolicy.app_name)
    ).all()
    return [_to_read(policy) for policy in policies]


@router.put("/{child_user_id}", response_model=PolicyRead)
def upsert_child_policy(
    child_user_id: int,
    payload: PolicyWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> PolicyRead:
    child = _family_child(session, current_user, child_user_id)
    assert child.id is not None and current_user.family_id is not None
    policy = session.exec(
        select(AppRestrictionPolicy).where(
            AppRestrictionPolicy.child_user_id == child.id,
            AppRestrictionPolicy.package_name == payload.package_name,
        )
    ).first()
    if policy is None:
        policy = AppRestrictionPolicy(
            family_id=current_user.family_id,
            child_user_id=child.id,
            app_name=payload.app_name,
            package_name=payload.package_name,
            time_limit_mins=payload.time_limit_mins,
            is_blocked=payload.is_blocked,
            updated_at=utcnow(),
        )
    else:
        policy.app_name = payload.app_name
        policy.time_limit_mins = payload.time_limit_mins
        policy.is_blocked = payload.is_blocked
        policy.updated_at = utcnow()
    session.add(policy)
    session.commit()
    session.refresh(policy)
    return _to_read(policy)


@router.delete("/{child_user_id}/{package_name}", status_code=status.HTTP_204_NO_CONTENT)
def delete_child_policy(
    child_user_id: int,
    package_name: str,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> None:
    child = _family_child(session, current_user, child_user_id)
    policy = session.exec(
        select(AppRestrictionPolicy).where(
            AppRestrictionPolicy.family_id == current_user.family_id,
            AppRestrictionPolicy.child_user_id == child.id,
            AppRestrictionPolicy.package_name == package_name,
        )
    ).first()
    if policy is None:
        raise HTTPException(status_code=404, detail="Policy not found")
    session.delete(policy)
    session.commit()
