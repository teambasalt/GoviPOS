package com.govipos.common.auth;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

/**
 * Thread-safe, in-memory holder for the active authenticated staff session and online
 * connectivity status across all GoviPOS JavaFX screens.
 *
 * <p>Key design guarantees:
 * <ul>
 *   <li>Raw Bearer tokens stay strictly in memory (never persisted to SQLite, files, or logs).</li>
 *   <li>{@link #onlineConnectedProperty()} is tracked separately from {@link #currentSessionProperty()}
 *       so transient rural network drops flip connectivity to {@code false} without wiping active
 *       local POS checkout carts, whereas HTTP {@code 401} / revoked {@code 403} responses call
 *       {@link #invalidateSession(String)} immediately.</li>
 * </ul>
 */
public class SessionManager {

    private static final SessionManager INSTANCE = new SessionManager();

    private final Clock clock;
    private final AtomicReference<AuthenticatedSession> sessionRef = new AtomicReference<>();
    private final AtomicBoolean onlineRef = new AtomicBoolean(true);

    private final ReadOnlyObjectWrapper<AuthenticatedSession> currentSessionProperty =
            new ReadOnlyObjectWrapper<>(this, "currentSession", null);
    private final ReadOnlyBooleanWrapper onlineConnectedProperty =
            new ReadOnlyBooleanWrapper(this, "onlineConnected", true);

    private final List<Consumer<String>> invalidationListeners = new CopyOnWriteArrayList<>();

    public SessionManager() {
        this(Clock.systemUTC());
    }

    public SessionManager(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Returns the application-wide shared {@link SessionManager}.
     */
    public static SessionManager getInstance() {
        return INSTANCE;
    }

    /**
     * Activates a newly authenticated session from {@code POST /auth/login} (or future Quick Login).
     */
    public void activateSession(AuthenticatedSession session) {
        Objects.requireNonNull(session, "session must not be null");
        if (!session.hasAccessToken()) {
            throw new IllegalArgumentException("Authenticated session must contain a non-empty access token.");
        }
        sessionRef.set(session);
        onlineRef.set(true);
        runOnUiThreadIfAvailable(() -> {
            currentSessionProperty.set(session);
            onlineConnectedProperty.set(true);
        });
    }

    /**
     * Updates the current session profile and permissions after {@code GET /auth/me}
     * while preserving the existing in-memory Bearer token.
     */
    public AuthenticatedSession updateAuthenticatedProfile(AuthenticatedSession refreshedProfile) {
        Objects.requireNonNull(refreshedProfile, "refreshedProfile must not be null");
        AuthenticatedSession existing = sessionRef.get();
        AuthenticatedSession merged = refreshedProfile;
        if (!refreshedProfile.hasAccessToken() && existing != null && existing.hasAccessToken()) {
            merged = refreshedProfile.withAccessToken(existing.accessToken(), existing.tokenType());
        }
        if (!merged.hasAccessToken()) {
            throw new IllegalStateException("Cannot refresh session profile when no active token exists.");
        }
        final AuthenticatedSession updated = merged;
        sessionRef.set(updated);
        onlineRef.set(true);
        runOnUiThreadIfAvailable(() -> {
            currentSessionProperty.set(updated);
            onlineConnectedProperty.set(true);
        });
        return updated;
    }

    /**
     * Returns the currently stored session if present (callers should check {@link #isAuthenticated()}
     * or {@link PermissionGuard} to enforce expiration and RBAC rules).
     */
    public Optional<AuthenticatedSession> currentSession() {
        return Optional.ofNullable(sessionRef.get());
    }

    /**
     * Returns the active Bearer token only when an unexpired session is present.
     * Automatically invalidates the local session if {@code expires_at} has passed.
     */
    public Optional<String> activeAccessToken() {
        AuthenticatedSession session = sessionRef.get();
        if (session == null || !session.hasAccessToken()) {
            return Optional.empty();
        }
        if (session.isExpired(clock.instant())) {
            invalidateSession("Your session has expired. Please sign in again.");
            return Optional.empty();
        }
        return Optional.of(session.accessToken());
    }

    /**
     * Returns {@code true} strictly when an active, non-expired session is currently held.
     */
    public boolean isAuthenticated() {
        AuthenticatedSession session = sessionRef.get();
        if (session == null || !session.hasAccessToken() || !session.isActiveAccount()) {
            return false;
        }
        if (session.isExpired(clock.instant())) {
            invalidateSession("Your session has expired. Please sign in again.");
            return false;
        }
        return true;
    }

    /**
     * Clears the active session quietly (used for normal user-initiated Sign Out).
     */
    public void clearSession() {
        sessionRef.set(null);
        runOnUiThreadIfAvailable(() -> currentSessionProperty.set(null));
    }

    /**
     * Clears the active session due to expiration or server-side revocation (role change,
     * branch change, account deactivation, or invalid token) and notifies registered listeners.
     */
    public void invalidateSession(String reason) {
        AuthenticatedSession removed = sessionRef.getAndSet(null);
        if (removed == null) {
            return;
        }
        String cleanReason = (reason == null || reason.isBlank())
                ? "Session is no longer valid. Please sign in again."
                : reason.trim();

        runOnUiThreadIfAvailable(() -> {
            currentSessionProperty.set(null);
            for (Consumer<String> listener : invalidationListeners) {
                listener.accept(cleanReason);
            }
        });
    }

    /**
     * Updates backend online reachability without clearing the active session on network drops.
     */
    public void markOnlineConnected(boolean connected) {
        onlineRef.set(connected);
        runOnUiThreadIfAvailable(() -> onlineConnectedProperty.set(connected));
    }

    public boolean isOnlineConnected() {
        return onlineRef.get();
    }

    public ReadOnlyObjectProperty<AuthenticatedSession> currentSessionProperty() {
        return currentSessionProperty.getReadOnlyProperty();
    }

    public ReadOnlyBooleanProperty onlineConnectedProperty() {
        return onlineConnectedProperty.getReadOnlyProperty();
    }

    public void addSessionInvalidatedListener(Consumer<String> listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        invalidationListeners.add(listener);
    }

    public void removeSessionInvalidatedListener(Consumer<String> listener) {
        invalidationListeners.remove(listener);
    }

    public Instant now() {
        return clock.instant();
    }

    private static void runOnUiThreadIfAvailable(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
            return;
        }
        try {
            Platform.runLater(action);
        } catch (IllegalStateException toolkitNotInitialized) {
            // Headless JUnit tests run without starting the JavaFX UI toolkit; execute synchronously.
            action.run();
        }
    }
}
