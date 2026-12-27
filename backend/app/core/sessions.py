"""Reusable server-side session token and lifecycle management for GoviPOS.

Supports:
- Common login across all 4 staff roles (Phase 03 / Phase 07)
- Header Change Role / Quick Login session switching (Future)
- Instant server-side session invalidation on logout, expiration, role changes,
  branch transfers/deactivations, account deactivation, and password changes.

All database functions call ``db.flush()`` rather than ``db.commit()`` so callers
can combine session creation or revocation with account/role updates atomically.
"""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
import enum
import hashlib
import secrets

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import MAX_SESSION_TTL_MINUTES, get_session_ttl_minutes
from app.models.auth import UserSession

# 32 random bytes -> 256 bits of cryptographic entropy in URL-safe Base64 form.
SESSION_TOKEN_BYTES = 32
MAX_REVOKE_REASON_LENGTH = 50


class SessionRevokeReason(str, enum.Enum):
    """Standardized audit reasons stored in ``user_sessions.revoked_reason``."""

    LOGOUT = "LOGOUT"
    EXPIRED = "EXPIRED"
    ROLE_CHANGED = "ROLE_CHANGED"
    BRANCH_CHANGED = "BRANCH_CHANGED"
    BRANCH_DEACTIVATED = "BRANCH_DEACTIVATED"
    ACCOUNT_DEACTIVATED = "ACCOUNT_DEACTIVATED"
    PASSWORD_CHANGED = "PASSWORD_CHANGED"
    REPLACED = "REPLACED"


def _utc_now(now: datetime | None = None) -> datetime:
    """Return a timezone-aware UTC timestamp."""
    if now is None:
        return datetime.now(timezone.utc)
    if now.tzinfo is None:
        return now.replace(tzinfo=timezone.utc)
    return now.astimezone(timezone.utc)


def _normalize_revoke_reason(reason: SessionRevokeReason | str) -> str:
    """Validate and normalize a session revocation reason string."""
    raw = reason.value if isinstance(reason, SessionRevokeReason) else str(reason or "")
    cleaned = raw.strip().upper()
    if not cleaned:
        return SessionRevokeReason.LOGOUT.value
    return cleaned[:MAX_REVOKE_REASON_LENGTH]


def generate_session_token() -> str:
    """Generate a cryptographically random opaque bearer token."""
    return secrets.token_urlsafe(SESSION_TOKEN_BYTES)


def hash_session_token(raw_token: str) -> str:
    """Return the 64-character SHA-256 hex digest of ``raw_token``.

    Raw bearer tokens are never stored in PostgreSQL; only this hash is persisted.
    """
    if not isinstance(raw_token, str) or not raw_token.strip():
        raise ValueError("Session token must be a non-empty string.")
    cleaned = raw_token.strip()
    return hashlib.sha256(cleaned.encode("utf-8")).hexdigest()


def is_session_expired(
    user_session: UserSession,
    *,
    now: datetime | None = None,
) -> bool:
    """Return True if ``user_session.expires_at`` is at or before ``now``."""
    current_time = _utc_now(now)
    expires_at = _utc_now(user_session.expires_at)
    return current_time >= expires_at


def create_user_session(
    db: Session,
    *,
    user_id: int,
    role_id: int,
    branch_id: int | None = None,
    ttl_minutes: int | None = None,
    now: datetime | None = None,
) -> tuple[str, UserSession]:
    """Create and flush a new active ``UserSession`` record.

    Returns ``(raw_token, user_session)`` so the raw bearer token is sent once to
    the authenticated client while only ``token_hash`` is saved in PostgreSQL.
    """
    resolved_ttl = get_session_ttl_minutes() if ttl_minutes is None else ttl_minutes
    if not isinstance(resolved_ttl, int) or resolved_ttl <= 0 or resolved_ttl > MAX_SESSION_TTL_MINUTES:
        raise ValueError(
            f"Session TTL must be between 1 and {MAX_SESSION_TTL_MINUTES} minutes."
        )

    issued_at = _utc_now(now)
    raw_token = generate_session_token()
    token_hash = hash_session_token(raw_token)

    user_session = UserSession(
        token_hash=token_hash,
        user_id=user_id,
        role_id=role_id,
        branch_id=branch_id,
        is_active=True,
        created_at=issued_at,
        last_activity_at=issued_at,
        expires_at=issued_at + timedelta(minutes=resolved_ttl),
        revoked_at=None,
        revoked_reason=None,
    )
    db.add(user_session)
    db.flush()
    return raw_token, user_session


def find_session_by_token(db: Session, raw_token: str) -> UserSession | None:
    """Look up a ``UserSession`` by hashing ``raw_token``; returns ``None`` if blank or missing."""
    if not isinstance(raw_token, str) or not raw_token.strip():
        return None
    token_hash = hash_session_token(raw_token)
    return db.scalar(select(UserSession).where(UserSession.token_hash == token_hash))


def touch_session_activity(
    db: Session,
    user_session: UserSession,
    *,
    now: datetime | None = None,
) -> UserSession:
    """Update ``last_activity_at`` on an active session (used by the staff directory activity column)."""
    user_session.last_activity_at = _utc_now(now)
    db.flush()
    return user_session


def revoke_session(
    db: Session,
    user_session: UserSession,
    *,
    reason: SessionRevokeReason | str = SessionRevokeReason.LOGOUT,
    now: datetime | None = None,
) -> bool:
    """Mark a single ``UserSession`` inactive on the server without overwriting prior revocations."""
    if not user_session.is_active:
        return False

    user_session.is_active = False
    user_session.revoked_at = _utc_now(now)
    user_session.revoked_reason = _normalize_revoke_reason(reason)
    db.flush()
    return True


def revoke_session_by_token(
    db: Session,
    raw_token: str,
    *,
    reason: SessionRevokeReason | str = SessionRevokeReason.LOGOUT,
    now: datetime | None = None,
) -> bool:
    """Look up a session by its raw bearer token and revoke it if currently active."""
    user_session = find_session_by_token(db, raw_token)
    if user_session is None:
        return False
    return revoke_session(db, user_session, reason=reason, now=now)


def revoke_user_sessions(
    db: Session,
    user_id: int,
    *,
    reason: SessionRevokeReason | str,
    exclude_session_id: int | None = None,
    now: datetime | None = None,
) -> int:
    """Invalidate all active sessions for ``user_id`` (role/branch/status/password changes).

    Returns the number of active sessions newly revoked.
    """
    query = select(UserSession).where(
        UserSession.user_id == user_id,
        UserSession.is_active.is_(True),
    )
    if exclude_session_id is not None:
        query = query.where(UserSession.id != exclude_session_id)

    active_sessions = db.scalars(query).all()
    revoked_time = _utc_now(now)
    normalized_reason = _normalize_revoke_reason(reason)

    count = 0
    for item in active_sessions:
        if revoke_session(db, item, reason=normalized_reason, now=revoked_time):
            count += 1
    return count
