"""Family management and 6-digit pairing code endpoints."""

import secrets
from datetime import datetime, timedelta

from fastapi import APIRouter, Depends, HTTPException, Request, Response, status
from pydantic import BaseModel, Field
from sqlmodel import Session, select

from app.core.config import settings
from app.core.rate_limit import get_user_or_ip_key, limiter, pairing_lockout
from app.core.security import ensure_utc, get_current_user, require_roles
from app.db.models import AgeGroup, Device, Family, User, UserRole, utcnow
from app.db.session import get_session
from app.routers.auth import ensure_default_child_consents
from app.services.fcm_service import send_policy_sync

router = APIRouter(prefix="/family", tags=["family"])


class FamilyCreateRequest(BaseModel):
    family_name: str = Field(min_length=1, max_length=120)


class FamilyRead(BaseModel):
    id: int
    family_name: str
    created_at: datetime


class FamilyMemberRead(BaseModel):
    id: int
    name: str
    role: UserRole
    age_group: AgeGroup
    instant_locked: bool
    created_at: datetime


class DeviceRead(BaseModel):
    id: int
    child_user_id: int
    device_name: str
    os_type: str
    last_seen_at: datetime | None


class FamilyDetailsResponse(BaseModel):
    id: int
    family_name: str
    created_at: datetime
    members: list[FamilyMemberRead]
    devices: list[DeviceRead]


class PairingCodeResponse(BaseModel):
    family_id: int
    family_name: str
    pairing_code: str
    expires_at: datetime


class PairDeviceRequest(BaseModel):
    pairing_code: str = Field(min_length=6, max_length=6, pattern=r"^\d{6}$")
    device_name: str = Field(min_length=1, max_length=120)
    os_type: str = Field(default="android", min_length=1, max_length=30)


class PairDeviceResponse(BaseModel):
    family_id: int
    family_name: str
    device_id: int
    device_name: str
    os_type: str


class ChildAgeGroupUpdate(BaseModel):
    age_group: AgeGroup


class ChildAgeGroupRead(BaseModel):
    child_user_id: int
    age_group: AgeGroup


def _find_active_family_by_code(session: Session, code: str) -> Family | None:
    now = utcnow()
    candidates = session.exec(select(Family).where(Family.pairing_code == code)).all()
    for family in candidates:
        if family.pairing_expires_at is not None and ensure_utc(family.pairing_expires_at) > now:
            return family
    return None


def _generate_unique_pairing_code(session: Session) -> str:
    for _ in range(25):
        candidate = f"{secrets.randbelow(1_000_000):06d}"
        if _find_active_family_by_code(session, candidate) is None:
            return candidate
    raise HTTPException(
        status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
        detail="Could not generate unique pairing code",
    )


@router.post("", response_model=FamilyRead, status_code=status.HTTP_201_CREATED)
def create_family(
    payload: FamilyCreateRequest,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> FamilyRead:
    if current_user.family_id is not None:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="User already belongs to a family",
        )
    family = Family(family_name=payload.family_name.strip())
    session.add(family)
    session.flush()
    current_user.family_id = family.id
    session.add(current_user)
    session.commit()
    session.refresh(family)
    assert family.id is not None
    return FamilyRead(id=family.id, family_name=family.family_name, created_at=family.created_at)


@router.get("", response_model=FamilyDetailsResponse)
def get_family(
    current_user: User = Depends(get_current_user),
    session: Session = Depends(get_session),
) -> FamilyDetailsResponse:
    if current_user.role == UserRole.ADMIN:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Admins cannot access family membership",
        )
    if current_user.family_id is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="User does not belong to a family",
        )
    family = session.get(Family, current_user.family_id)
    if family is None or family.id is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Family not found")

    members = session.exec(
        select(User).where(User.family_id == family.id).order_by(User.id)
    ).all()
    child_ids = [m.id for m in members if m.id is not None and m.role == UserRole.CHILD]
    devices: list[Device] = []
    if child_ids:
        devices = list(
            session.exec(select(Device).where(Device.child_user_id.in_(child_ids))).all()  # type: ignore[attr-defined]
        )

    return FamilyDetailsResponse(
        id=family.id,
        family_name=family.family_name,
        created_at=family.created_at,
        members=[
            FamilyMemberRead(
                id=m.id,
                name=m.name,
                role=m.role,
                age_group=m.age_group,
                instant_locked=m.instant_locked if m.role == UserRole.CHILD else False,
                created_at=m.created_at,
            )
            for m in members
            if m.id is not None
        ],
        devices=[
            DeviceRead(
                id=d.id,
                child_user_id=d.child_user_id,
                device_name=d.device_name,
                os_type=d.os_type,
                last_seen_at=d.last_seen_at,
            )
            for d in devices
            if d.id is not None
        ],
    )


@router.patch(
    "/child/{child_user_id}/age-group",
    response_model=ChildAgeGroupRead,
)
def set_child_age_group(
    child_user_id: int,
    payload: ChildAgeGroupUpdate,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> ChildAgeGroupRead:
    child = session.get(User, child_user_id)
    if (
        child is None
        or child.role != UserRole.CHILD
        or current_user.family_id is None
        or child.family_id != current_user.family_id
    ):
        raise HTTPException(status_code=404, detail="Child not found")
    child.age_group = payload.age_group
    session.add(child)
    session.commit()
    send_policy_sync(session, child_user_id)
    return ChildAgeGroupRead(child_user_id=child_user_id, age_group=child.age_group)


@router.post("/pairing-code", response_model=PairingCodeResponse)
def generate_pairing_code(
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> PairingCodeResponse:
    if current_user.family_id is None:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Parent must create or join a family first",
        )
    family = session.get(Family, current_user.family_id)
    if family is None or family.id is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Family not found")

    code = _generate_unique_pairing_code(session)
    expires_at = utcnow() + timedelta(minutes=settings.pairing_code_expire_minutes)
    family.pairing_code = code
    family.pairing_expires_at = expires_at
    session.add(family)
    session.commit()
    return PairingCodeResponse(
        family_id=family.id,
        family_name=family.family_name,
        pairing_code=code,
        expires_at=expires_at,
    )


@router.post("/pair", response_model=PairDeviceResponse, status_code=status.HTTP_201_CREATED)
@limiter.limit(lambda: settings.pair_rate_limit)
@limiter.limit(lambda: settings.pair_rate_limit, key_func=get_user_or_ip_key)
def pair_child_device(
    request: Request,
    response: Response,
    payload: PairDeviceRequest,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> PairDeviceResponse:
    assert current_user.id is not None
    pairing_lockout.check_not_locked(current_user.id)

    family = _find_active_family_by_code(session, payload.pairing_code)
    if family is None or family.id is None:
        pairing_lockout.record_failure(current_user.id)
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Invalid or expired pairing code",
        )
    if current_user.family_id is not None and current_user.family_id != family.id:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Child already belongs to another family",
        )

    # Single-use pairing code: clear immediately on redemption.
    family.pairing_code = None
    family.pairing_expires_at = None
    session.add(family)

    current_user.family_id = family.id
    session.add(current_user)
    device = Device(
        child_user_id=current_user.id,
        device_name=payload.device_name.strip(),
        os_type=payload.os_type.strip().lower(),
        last_seen_at=utcnow(),
    )
    session.add(device)
    ensure_default_child_consents(session, current_user.id)
    session.commit()
    session.refresh(device)
    assert device.id is not None
    pairing_lockout.clear(current_user.id)

    return PairDeviceResponse(
        family_id=family.id,
        family_name=family.family_name,
        device_id=device.id,
        device_name=device.device_name,
        os_type=device.os_type,
    )
