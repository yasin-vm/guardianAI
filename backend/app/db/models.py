"""GuardianAI database models.

Design notes
* Enums are stored as VARCHAR (not native PostgreSQL ENUM types), which keeps
  migrations simple and portable.
* Consent defaults to REVOKED: nothing is shared with a Parent until the Child
  explicitly grants it (Child-Controlled Consent Model).
* Milestone 5 adds schedules, time-extension exceptions, device app status,
  age tiers, instant lock, and Firebase Cloud Messaging tokens.
"""

from datetime import date, datetime, time, timezone
from enum import Enum

import sqlalchemy as sa
from sqlmodel import Field, SQLModel

# --------------------------------------------------------------------------
# Helpers
# --------------------------------------------------------------------------

DateTimeTZ = sa.DateTime(timezone=True)


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


def enum_type(enum_cls: type[Enum]) -> sa.Enum:
    return sa.Enum(enum_cls, native_enum=False, length=32, validate_strings=True)


# --------------------------------------------------------------------------
# Enums
# --------------------------------------------------------------------------


class UserRole(str, Enum):
    PARENT = "PARENT"
    CHILD = "CHILD"
    ADMIN = "ADMIN"


class PermissionType(str, Enum):
    usage_summary = "usage_summary"
    flagged_searches = "flagged_searches"
    live_location = "live_location"
    location_history = "location_history"
    notifications = "notifications"
    notification_content = "notification_content"


class ConsentStatus(str, Enum):
    GRANTED = "GRANTED"
    REVOKED = "REVOKED"


class FlaggedSourceType(str, Enum):
    search = "search"
    notification = "notification"
    purchase_alert = "purchase_alert"


class SOSStatus(str, Enum):
    ACTIVE = "ACTIVE"
    RESOLVED = "RESOLVED"
    CANCELLED = "CANCELLED"


class AlertSeverity(str, Enum):
    INFO = "INFO"
    WARNING = "WARNING"
    CRITICAL = "CRITICAL"


class NotificationSeverity(str, Enum):
    LOW = "LOW"
    MEDIUM = "MEDIUM"
    HIGH = "HIGH"


class AuditResult(str, Enum):
    ALLOWED = "ALLOWED"
    DENIED = "DENIED"


class AgeGroup(str, Enum):
    KIDS_6_10 = "KIDS_6_10"
    PRETEEN_11_14 = "PRETEEN_11_14"
    TEEN_15_17 = "TEEN_15_17"


class FocusSessionStatus(str, Enum):
    ACTIVE = "ACTIVE"
    COMPLETED = "COMPLETED"
    CANCELLED = "CANCELLED"


class RewardStatus(str, Enum):
    PENDING = "PENDING"
    APPROVED = "APPROVED"


class WeeklyGoalType(str, Enum):
    FOCUS_MINUTES = "FOCUS_MINUTES"
    COMPLETED_SESSIONS = "COMPLETED_SESSIONS"


class ScheduleType(str, Enum):
    BEDTIME = "BEDTIME"
    SCHOOL = "SCHOOL"


class TimeExtensionStatus(str, Enum):
    PENDING = "PENDING"
    APPROVED = "APPROVED"
    DENIED = "DENIED"


class PaymentMode(str, Enum):
    BLOCKED = "BLOCKED"
    APPROVAL_REQUIRED = "APPROVAL_REQUIRED"
    ALLOWANCE_LIMITED = "ALLOWANCE_LIMITED"


class PaymentEventType(str, Enum):
    PURCHASE_ATTEMPT = "PURCHASE_ATTEMPT"
    SPEND_LOGGED = "SPEND_LOGGED"
    LIMIT_REACHED = "LIMIT_REACHED"


class PaymentEventStatus(str, Enum):
    ALERTED = "ALERTED"
    APPROVED = "APPROVED"
    DENIED = "DENIED"
    LOGGED = "LOGGED"


# --------------------------------------------------------------------------
# 1. families
# --------------------------------------------------------------------------


class Family(SQLModel, table=True):
    __tablename__ = "families"

    id: int | None = Field(default=None, primary_key=True)
    family_name: str = Field(max_length=120)
    # Not unique: 6-digit codes are short-lived and reused. Uniqueness among
    # *active* codes is enforced in application logic (Milestone 2).
    pairing_code: str | None = Field(default=None, max_length=6, index=True)
    pairing_expires_at: datetime | None = Field(default=None, sa_type=DateTimeTZ)
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 2. users
# --------------------------------------------------------------------------


class User(SQLModel, table=True):
    __tablename__ = "users"

    id: int | None = Field(default=None, primary_key=True)
    family_id: int | None = Field(default=None, foreign_key="families.id", index=True)
    role: UserRole = Field(sa_type=enum_type(UserRole), index=True)
    name: str = Field(max_length=120)
    email: str = Field(max_length=254, unique=True, index=True)
    password_hash: str = Field(max_length=255)
    emergency_pin_hash: str | None = Field(default=None, max_length=255)
    pin_failed_attempts: int = Field(default=0)
    pin_locked_until: datetime | None = Field(default=None, sa_type=DateTimeTZ)
    age_group: AgeGroup = Field(
        default=AgeGroup.PRETEEN_11_14, sa_type=enum_type(AgeGroup)
    )
    instant_locked: bool = Field(default=False)
    setup_lock_enabled: bool = Field(
        default=False, sa_column_kwargs={"server_default": sa.false()}
    )
    parent_share_location: bool = Field(
        default=False, sa_column_kwargs={"server_default": sa.false()}
    )
    parent_last_lat: float | None = Field(default=None)
    parent_last_lng: float | None = Field(default=None)
    parent_location_updated_at: datetime | None = Field(default=None, sa_type=DateTimeTZ)
    fcm_token: str | None = Field(default=None, max_length=4096)
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 3. devices
# --------------------------------------------------------------------------


class Device(SQLModel, table=True):
    __tablename__ = "devices"

    id: int | None = Field(default=None, primary_key=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    device_name: str = Field(max_length=120)
    os_type: str = Field(default="android", max_length=30)
    fcm_token: str | None = Field(default=None, max_length=4096)
    latest_lat: float | None = Field(default=None)
    latest_lng: float | None = Field(default=None)
    battery_level: int | None = Field(default=None)
    last_seen_at: datetime | None = Field(default=None, sa_type=DateTimeTZ)
    active_package: str | None = Field(default=None, max_length=255)
    active_app_name: str | None = Field(default=None, max_length=200)
    active_since: datetime | None = Field(default=None, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 4. consent_permissions
# --------------------------------------------------------------------------


class ConsentPermission(SQLModel, table=True):
    __tablename__ = "consent_permissions"
    __table_args__ = (
        sa.UniqueConstraint(
            "child_user_id", "permission_type", name="uq_consent_child_permission"
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    permission_type: PermissionType = Field(sa_type=enum_type(PermissionType))
    status: ConsentStatus = Field(
        default=ConsentStatus.REVOKED, sa_type=enum_type(ConsentStatus)
    )
    updated_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 5. consent_history
# --------------------------------------------------------------------------


class ConsentHistory(SQLModel, table=True):
    __tablename__ = "consent_history"

    id: int | None = Field(default=None, primary_key=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    permission_type: PermissionType = Field(sa_type=enum_type(PermissionType))
    old_status: ConsentStatus | None = Field(
        default=None, sa_type=enum_type(ConsentStatus)
    )
    new_status: ConsentStatus = Field(sa_type=enum_type(ConsentStatus))
    changed_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 6. usage_logs
# --------------------------------------------------------------------------


class UsageLog(SQLModel, table=True):
    __tablename__ = "usage_logs"
    __table_args__ = (
        sa.CheckConstraint("duration_mins >= 0", name="ck_usage_duration"),
        sa.CheckConstraint(
            "launch_count IS NULL OR launch_count >= 0",
            name="ck_usage_launch_count",
        ),
        sa.UniqueConstraint(
            "device_id",
            "usage_date",
            "package_name",
            name="uq_usage_device_date_package",
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    device_id: int = Field(foreign_key="devices.id", index=True)
    app_name: str = Field(max_length=200)
    package_name: str = Field(max_length=255, index=True)
    category: str = Field(default="other", max_length=50)
    duration_mins: int = Field(default=0)
    launch_count: int | None = Field(default=None)
    recorded_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ, index=True)
    usage_date: date = Field(
        default_factory=lambda: datetime.now(timezone.utc).date(),
        index=True,
    )


class DeviceDailyStat(SQLModel, table=True):
    __tablename__ = "device_daily_stats"
    __table_args__ = (
        sa.UniqueConstraint(
            "device_id",
            "stat_date",
            name="uq_device_daily_stats_device_date",
        ),
        sa.CheckConstraint(
            "unlock_count IS NULL OR unlock_count >= 0",
            name="ck_device_daily_stats_unlock_count",
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    device_id: int = Field(foreign_key="devices.id", index=True)
    stat_date: date = Field(index=True)
    unlock_count: int | None = Field(default=None)
    updated_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


class HabitInsight(SQLModel, table=True):
    __tablename__ = "habit_insights"
    __table_args__ = (
        sa.UniqueConstraint(
            "child_user_id", "summary_date", name="uq_habit_child_summary_date"
        ),
        sa.CheckConstraint("study_mins >= 0", name="ck_habit_study_mins"),
        sa.CheckConstraint(
            "entertainment_mins >= 0", name="ck_habit_entertainment_mins"
        ),
        sa.CheckConstraint("other_mins >= 0", name="ck_habit_other_mins"),
        sa.CheckConstraint("focus_score >= 0 AND focus_score <= 100", name="ck_habit_focus_score"),
    )

    id: int | None = Field(default=None, primary_key=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    summary_date: date = Field(index=True)
    study_mins: int
    entertainment_mins: int
    other_mins: int
    focus_score: int
    coaching_tip: str = Field(sa_type=sa.Text)
    parent_insight: str = Field(sa_type=sa.Text)
    generated_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


class FlaggedNotificationAlert(SQLModel, table=True):
    __tablename__ = "flagged_notification_alerts"
    __table_args__ = (
        sa.CheckConstraint(
            "confidence >= 0 AND confidence <= 1", name="ck_notification_confidence"
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    source_app: str = Field(max_length=120)
    scrubbed_excerpt: str = Field(sa_type=sa.Text)
    severity: NotificationSeverity = Field(
        sa_type=sa.Enum(
            NotificationSeverity, native_enum=False, length=16, validate_strings=True
        )
    )
    category: str = Field(max_length=50)
    confidence: float
    parent_ack: bool = Field(default=False)
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


class SystemConfig(SQLModel, table=True):
    __tablename__ = "system_config"

    key: str = Field(primary_key=True, max_length=100)
    value: str = Field(sa_type=sa.Text)
    updated_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


class LocationHistory(SQLModel, table=True):
    __tablename__ = "location_history"

    id: int | None = Field(default=None, primary_key=True)
    device_id: int = Field(foreign_key="devices.id", index=True)
    latitude: float
    longitude: float
    recorded_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ, index=True)
    is_mock: bool = Field(default=False, sa_column_kwargs={"server_default": sa.false()})


# --------------------------------------------------------------------------
# 7. app_restriction_policies
# --------------------------------------------------------------------------


class AppRestrictionPolicy(SQLModel, table=True):
    __tablename__ = "app_restriction_policies"
    __table_args__ = (
        sa.UniqueConstraint(
            "child_user_id", "package_name", name="uq_policy_child_package"
        ),
        sa.CheckConstraint(
            "time_limit_mins IS NULL OR time_limit_mins >= 0", name="ck_policy_limit"
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    app_name: str = Field(max_length=200)
    package_name: str = Field(max_length=255)
    time_limit_mins: int | None = Field(default=None)
    is_blocked: bool = Field(default=False)
    updated_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


class ScheduleRule(SQLModel, table=True):
    __tablename__ = "schedule_rules"

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    schedule_type: ScheduleType = Field(sa_type=enum_type(ScheduleType))
    days_of_week: list[int] = Field(
        default_factory=list, sa_column=sa.Column(sa.JSON, nullable=False)
    )
    start_time: time
    end_time: time
    enabled: bool = Field(default=True)
    allowed_packages: list[str] = Field(
        default_factory=list, sa_column=sa.Column(sa.JSON, nullable=False)
    )


class TimeExtensionRequest(SQLModel, table=True):
    __tablename__ = "time_extension_requests"
    __table_args__ = (
        sa.CheckConstraint("requested_mins IN (15, 30)", name="ck_extension_minutes"),
        sa.CheckConstraint(
            "granted_mins IS NULL OR (granted_mins >= 1 AND granted_mins <= 1440)",
            name="ck_extension_granted_minutes",
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    app_name: str = Field(max_length=200)
    package_name: str = Field(max_length=255)
    requested_mins: int
    granted_mins: int | None = Field(default=None)
    reason: str | None = Field(default=None, max_length=200)
    status: TimeExtensionStatus = Field(
        default=TimeExtensionStatus.PENDING,
        sa_type=enum_type(TimeExtensionStatus),
        index=True,
    )
    decided_by: int | None = Field(default=None, foreign_key="users.id")
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)
    expires_at: datetime | None = Field(default=None, sa_type=DateTimeTZ, index=True)


# --------------------------------------------------------------------------
# Child installed app catalog
# --------------------------------------------------------------------------


class ChildInstalledApp(SQLModel, table=True):
    __tablename__ = "child_installed_apps"
    __table_args__ = (
        sa.UniqueConstraint(
            "child_user_id", "package_name", name="uq_installed_app_child_package"
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    package_name: str = Field(max_length=255)
    app_name: str = Field(max_length=200)
    category: str = Field(max_length=50)
    updated_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 8. flagged_content_logs
# --------------------------------------------------------------------------


class FlaggedContentLog(SQLModel, table=True):
    __tablename__ = "flagged_content_logs"

    id: int | None = Field(default=None, primary_key=True)
    device_id: int = Field(foreign_key="devices.id", index=True)
    source_type: FlaggedSourceType = Field(sa_type=enum_type(FlaggedSourceType))
    snippet: str = Field(sa_type=sa.Text)
    risk_label: str = Field(max_length=80)
    detected_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 9. ai_insights
# --------------------------------------------------------------------------


class AIInsight(SQLModel, table=True):
    __tablename__ = "ai_insights"
    __table_args__ = (
        sa.CheckConstraint("risk_score BETWEEN 0 AND 100", name="ck_insight_risk"),
    )

    id: int | None = Field(default=None, primary_key=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    risk_score: int
    predicted_next_day_mins: int | None = Field(default=None)
    summary_text: str = Field(sa_type=sa.Text)
    recommendation: str = Field(sa_type=sa.Text)
    generated_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 10. safe_zones
# --------------------------------------------------------------------------


class SafeZone(SQLModel, table=True):
    __tablename__ = "safe_zones"
    __table_args__ = (sa.CheckConstraint("radius_meters > 0", name="ck_zone_radius"),)

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    zone_name: str = Field(max_length=120)
    latitude: float
    longitude: float
    radius_meters: int
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# Milestone 8 geofences
# --------------------------------------------------------------------------


class Geofence(SQLModel, table=True):
    __tablename__ = "geofences"
    __table_args__ = (
        sa.CheckConstraint(
            "latitude >= -90 AND latitude <= 90", name="ck_geofence_latitude"
        ),
        sa.CheckConstraint(
            "longitude >= -180 AND longitude <= 180", name="ck_geofence_longitude"
        ),
        sa.CheckConstraint(
            "radius_meters >= 100 AND radius_meters <= 1000",
            name="ck_geofence_radius",
        ),
        sa.CheckConstraint(
            "zone_type IN ('SAFE', 'RESTRICTED')",
            name="ck_geofence_zone_type",
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    name: str = Field(max_length=120)
    latitude: float
    longitude: float
    radius_meters: int
    notify_on_entry: bool = Field(default=True)
    notify_on_exit: bool = Field(default=True)
    is_active: bool = Field(default=True)
    zone_type: str = Field(
        default="SAFE",
        max_length=20,
        sa_column_kwargs={"server_default": "SAFE"},
    )
    polygon_points_json: str | None = Field(default=None, sa_type=sa.Text)
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 11. emergency_sos
# --------------------------------------------------------------------------


class EmergencySOS(SQLModel, table=True):
    __tablename__ = "emergency_sos"

    id: int | None = Field(default=None, primary_key=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    device_id: int | None = Field(default=None, foreign_key="devices.id")
    latitude: float | None = Field(default=None)
    longitude: float | None = Field(default=None)
    status: SOSStatus = Field(default=SOSStatus.ACTIVE, sa_type=enum_type(SOSStatus))
    triggered_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# Milestone 8 Safety Net SOS events
# --------------------------------------------------------------------------


class SosEvent(SQLModel, table=True):
    __tablename__ = "sos_events"
    __table_args__ = (
        sa.CheckConstraint(
            "latitude IS NULL OR (latitude >= -90 AND latitude <= 90)",
            name="ck_sos_event_latitude",
        ),
        sa.CheckConstraint(
            "longitude IS NULL OR (longitude >= -180 AND longitude <= 180)",
            name="ck_sos_event_longitude",
        ),
        sa.CheckConstraint(
            "(latitude IS NULL) = (longitude IS NULL)",
            name="ck_sos_event_coordinate_pair",
        ),
        sa.CheckConstraint(
            "accuracy_meters IS NULL OR accuracy_meters >= 0",
            name="ck_sos_event_accuracy",
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    latitude: float | None = Field(default=None)
    longitude: float | None = Field(default=None)
    accuracy_meters: float | None = Field(default=None)
    note: str | None = Field(default=None, sa_type=sa.Text)
    resolved: bool = Field(default=False)
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ, index=True)
    resolved_at: datetime | None = Field(default=None, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 12. alerts
# --------------------------------------------------------------------------


class Alert(SQLModel, table=True):
    __tablename__ = "alerts"

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int | None = Field(default=None, foreign_key="users.id", index=True)
    alert_type: str = Field(max_length=60)
    severity: AlertSeverity = Field(
        default=AlertSeverity.INFO, sa_type=enum_type(AlertSeverity)
    )
    message: str = Field(sa_type=sa.Text)
    is_read: bool = Field(default=False)
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 13. system_logs_and_config
# --------------------------------------------------------------------------


class SystemLogAndConfig(SQLModel, table=True):
    __tablename__ = "system_logs_and_config"

    id: int | None = Field(default=None, primary_key=True)
    ai_service_enabled: bool = Field(default=True)
    event_type: str | None = Field(default=None, max_length=80)
    details: str | None = Field(default=None, sa_type=sa.Text)
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 14. refresh_tokens
# --------------------------------------------------------------------------


class RefreshToken(SQLModel, table=True):
    __tablename__ = "refresh_tokens"

    id: int | None = Field(default=None, primary_key=True)
    user_id: int = Field(foreign_key="users.id", index=True)
    token_hash: str = Field(max_length=255, unique=True, index=True)
    expires_at: datetime = Field(sa_type=DateTimeTZ)
    revoked_at: datetime | None = Field(default=None, sa_type=DateTimeTZ)
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# 15. audit_log
# --------------------------------------------------------------------------


class AuditLog(SQLModel, table=True):
    __tablename__ = "audit_log"

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    actor_user_id: int = Field(foreign_key="users.id", index=True)
    child_user_id: int | None = Field(default=None, foreign_key="users.id", index=True)
    action: str = Field(max_length=80)
    resource: str = Field(max_length=120)
    result: AuditResult = Field(sa_type=enum_type(AuditResult))
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# Milestone 9 Focus Mode & Rewards
# --------------------------------------------------------------------------


class FocusSession(SQLModel, table=True):
    __tablename__ = "focus_sessions"
    __table_args__ = (
        sa.CheckConstraint(
            "duration_mins >= 5 AND duration_mins <= 180",
            name="ck_focus_session_duration_mins",
        ),
        sa.CheckConstraint(
            "points_earned >= 0",
            name="ck_focus_session_points_earned",
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    duration_mins: int
    blocked_packages_json: str = Field(default="[]", sa_type=sa.Text)
    status: FocusSessionStatus = Field(
        default=FocusSessionStatus.ACTIVE, sa_type=enum_type(FocusSessionStatus)
    )
    points_earned: int = Field(default=0)
    started_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ, index=True)
    ended_at: datetime | None = Field(default=None, sa_type=DateTimeTZ)
    completed: bool = Field(default=False)


class Reward(SQLModel, table=True):
    __tablename__ = "rewards"
    __table_args__ = (
        sa.CheckConstraint(
            "bonus_mins >= 0 AND bonus_mins <= 240",
            name="ck_reward_bonus_mins",
        ),
        sa.CheckConstraint(
            "points_cost >= 0",
            name="ck_reward_points_cost",
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    title: str = Field(max_length=120)
    reason: str | None = Field(default=None, max_length=240)
    bonus_mins: int = Field(default=0)
    points_cost: int = Field(default=0)
    status: RewardStatus = Field(
        default=RewardStatus.PENDING, sa_type=enum_type(RewardStatus)
    )
    granted_by: int | None = Field(default=None, foreign_key="users.id")
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ, index=True)
    approved_at: datetime | None = Field(default=None, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# Milestone 9 (Part 2): Family Digital Contract & Weekly Goals
# --------------------------------------------------------------------------


class FamilyAgreementRule(SQLModel, table=True):
    __tablename__ = "family_agreement_rules"

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int | None = Field(default=None, foreign_key="users.id", index=True)
    title: str = Field(max_length=120)
    category: str = Field(default="GENERAL", max_length=40)
    description: str | None = Field(default=None, max_length=400)
    is_active: bool = Field(default=True)
    created_by: int | None = Field(default=None, foreign_key="users.id")
    parent_approved_at: datetime | None = Field(default=None, sa_type=DateTimeTZ)
    agreed_by_child: bool = Field(default=False)
    child_acknowledged_at: datetime | None = Field(default=None, sa_type=DateTimeTZ)
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ, index=True)
    updated_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


class WeeklyGoal(SQLModel, table=True):
    __tablename__ = "weekly_goals"
    __table_args__ = (
        sa.CheckConstraint(
            "target_value >= 1 AND target_value <= 5000",
            name="ck_weekly_goal_target_value",
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    week_start: date = Field(index=True)
    goal_type: WeeklyGoalType = Field(sa_type=enum_type(WeeklyGoalType))
    target_value: int
    created_by: int | None = Field(default=None, foreign_key="users.id")
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)
    updated_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


# --------------------------------------------------------------------------
# Feature A: Age-Tiered Payment & Game-Pack Limits
# --------------------------------------------------------------------------


class PaymentLimitRule(SQLModel, table=True):
    __tablename__ = "payment_limit_rules"
    __table_args__ = (
        sa.UniqueConstraint("child_user_id", name="uq_payment_limit_rule_child"),
        sa.CheckConstraint(
            "daily_limit_inr >= 0 AND daily_limit_inr <= 100000",
            name="ck_payment_daily_limit",
        ),
        sa.CheckConstraint(
            "monthly_limit_inr >= 0 AND monthly_limit_inr <= 500000",
            name="ck_payment_monthly_limit",
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    mode: PaymentMode = Field(
        default=PaymentMode.BLOCKED,
        sa_type=enum_type(PaymentMode),
    )
    daily_limit_inr: int = Field(default=0)
    monthly_limit_inr: int = Field(default=0)
    currency: str = Field(default="INR", max_length=8)
    block_game_packs: bool = Field(default=True)
    updated_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ)


class PaymentEvent(SQLModel, table=True):
    __tablename__ = "payment_events"
    __table_args__ = (
        sa.CheckConstraint(
            "amount_inr IS NULL OR (amount_inr >= 1 AND amount_inr <= 100000)",
            name="ck_payment_event_amount",
        ),
    )

    id: int | None = Field(default=None, primary_key=True)
    family_id: int = Field(foreign_key="families.id", index=True)
    child_user_id: int = Field(foreign_key="users.id", index=True)
    source_app: str = Field(max_length=80)
    event_type: PaymentEventType = Field(sa_type=enum_type(PaymentEventType))
    amount_inr: int | None = Field(default=None)
    note: str | None = Field(default=None, max_length=160)
    status: PaymentEventStatus = Field(
        default=PaymentEventStatus.ALERTED,
        sa_type=enum_type(PaymentEventStatus),
    )
    created_at: datetime = Field(default_factory=utcnow, sa_type=DateTimeTZ, index=True)
