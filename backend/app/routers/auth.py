"""Authentication endpoints: register, login, refresh, logout, current user."""

from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Request, Response, status
from pydantic import BaseModel, EmailStr, Field
from sqlmodel import Session, select

from app.core.config import settings
from app.core.rate_limit import limiter
from app.core.security import (
    create_access_token,
    create_refresh_token,
    decode_token,
    ensure_utc,
    get_current_user,
    hash_password,
    hash_token,
    verify_password,
)
from app.db.models import (
    ConsentPermission,
    ConsentStatus,
    Family,
    PermissionType,
    RefreshToken,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session

router = APIRouter(prefix="/auth", tags=["auth"])


class RegisterRequest(BaseModel):
    name: str = Field(min_length=1, max_length=120)
    email: EmailStr
    password: str = Field(min_length=10, max_length=128)
    role: UserRole
    family_name: str | None = Field(default=None, min_length=1, max_length=120)


class LoginRequest(BaseModel):
    email: EmailStr
    password: str = Field(min_length=1, max_length=128)


class RefreshRequest(BaseModel):
    refresh_token: str = Field(min_length=1)


class UserRead(BaseModel):
    id: int
    family_id: int | None
    role: UserRole
    name: str
    email: str
    created_at: datetime


class AuthResponse(BaseModel):
    access_token: str
    refresh_token: str
    token_type: str = "bearer"
    user: UserRead


def _to_user_read(user: User) -> UserRead:
    assert user.id is not None
    return UserRead(
        id=user.id,
        family_id=user.family_id,
        role=user.role,
        name=user.name,
        email=user.email,
        created_at=user.created_at,
    )


def _issue_tokens(session: Session, user: User) -> AuthResponse:
    assert user.id is not None
    access_token = create_access_token(
        user_id=user.id, role=user.role, family_id=user.family_id
    )
    raw_refresh, token_hash, expires_at = create_refresh_token(user_id=user.id)
    session.add(
        RefreshToken(
            user_id=user.id,
            token_hash=token_hash,
            expires_at=expires_at,
        )
    )
    session.commit()
    return AuthResponse(
        access_token=access_token,
        refresh_token=raw_refresh,
        user=_to_user_read(user),
    )


def ensure_default_child_consents(session: Session, child_user_id: int) -> None:
    """Ensure every permission type exists for a child, defaulting to REVOKED."""
    existing = set(
        session.exec(
            select(ConsentPermission.permission_type).where(
                ConsentPermission.child_user_id == child_user_id
            )
        ).all()
    )
    for perm_type in PermissionType:
        if perm_type not in existing:
            session.add(
                ConsentPermission(
                    child_user_id=child_user_id,
                    permission_type=perm_type,
                    status=ConsentStatus.REVOKED,
                )
            )


@router.post("/register", response_model=AuthResponse, status_code=status.HTTP_201_CREATED)
def register(payload: RegisterRequest, session: Session = Depends(get_session)) -> AuthResponse:
    if payload.role == UserRole.ADMIN:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="ADMIN accounts cannot be created via public registration",
        )

    normalized_email = payload.email.strip().lower()
    existing = session.exec(select(User).where(User.email == normalized_email)).first()
    if existing is not None:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail="Email already registered",
        )

    family_id: int | None = None
    if payload.role == UserRole.PARENT and payload.family_name:
        family = Family(family_name=payload.family_name.strip())
        session.add(family)
        session.flush()
        family_id = family.id
    elif payload.role != UserRole.PARENT and payload.family_name is not None:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Only parents can create a family during registration",
        )

    user = User(
        family_id=family_id,
        role=payload.role,
        name=payload.name.strip(),
        email=normalized_email,
        password_hash=hash_password(payload.password),
    )
    session.add(user)
    session.flush()

    if user.role == UserRole.CHILD:
        assert user.id is not None
        ensure_default_child_consents(session, user.id)

    session.commit()
    session.refresh(user)
    return _issue_tokens(session, user)


@router.post("/login", response_model=AuthResponse)
@limiter.limit(lambda: settings.login_rate_limit)
def login(
    request: Request,
    response: Response,
    payload: LoginRequest,
    session: Session = Depends(get_session),
) -> AuthResponse:
    normalized_email = payload.email.strip().lower()
    user = session.exec(select(User).where(User.email == normalized_email)).first()
    if user is None or not verify_password(payload.password, user.password_hash):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid email or password",
        )
    return _issue_tokens(session, user)


@router.post("/refresh", response_model=AuthResponse)
def refresh(payload: RefreshRequest, session: Session = Depends(get_session)) -> AuthResponse:
    claims = decode_token(payload.refresh_token, expected_type="refresh")
    token_hash = hash_token(payload.refresh_token)
    stored = session.exec(
        select(RefreshToken).where(RefreshToken.token_hash == token_hash)
    ).first()
    if stored is None:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Refresh token is invalid or revoked",
        )
    if stored.revoked_at is not None:
        now = utcnow()
        active_tokens = session.exec(
            select(RefreshToken).where(
                RefreshToken.user_id == stored.user_id,
                RefreshToken.revoked_at == None,  # noqa: E711
            )
        ).all()
        for token_row in active_tokens:
            token_row.revoked_at = now
            session.add(token_row)
        session.commit()
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Refresh token reuse detected; all sessions revoked",
        )
    if ensure_utc(stored.expires_at) <= utcnow():
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Refresh token is invalid or revoked",
        )

    user = session.get(User, int(claims["sub"]))
    if user is None or stored.user_id != user.id:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="User not found",
        )

    stored.revoked_at = utcnow()
    session.add(stored)
    session.commit()
    return _issue_tokens(session, user)


@router.post("/logout")
def logout(
    payload: RefreshRequest,
    current_user: User = Depends(get_current_user),
    session: Session = Depends(get_session),
) -> dict[str, str]:
    token_hash = hash_token(payload.refresh_token)
    stored = session.exec(
        select(RefreshToken).where(
            RefreshToken.token_hash == token_hash,
            RefreshToken.user_id == current_user.id,
        )
    ).first()
    if stored is not None and stored.revoked_at is None:
        stored.revoked_at = utcnow()
        session.add(stored)
        session.commit()
    return {"status": "logged_out"}


@router.get("/me", response_model=UserRead)
def me(current_user: User = Depends(get_current_user)) -> UserRead:
    return _to_user_read(current_user)
