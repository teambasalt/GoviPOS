package com.govipos.login.infrastructure;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

/**
 * Local non-sensitive preference store for the Login screen's "Remember this profile" option.
 *
 * <p>Persists only the staff member's normalized {@code staffId} and {@code roleCode}.
 * Passwords and Bearer session tokens are NEVER written to preferences or disk.
 */
public class RememberedProfileStore {

    private static final String KEY_STAFF_ID = "remembered_staff_id";
    private static final String KEY_ROLE_CODE = "remembered_role_code";

    private final Preferences preferences;

    public RememberedProfileStore() {
        this(Preferences.userNodeForPackage(RememberedProfileStore.class));
    }

    public RememberedProfileStore(Preferences preferences) {
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
    }

    /**
     * Immutable non-sensitive remembered staff profile.
     */
    public record RememberedProfile(String staffId, String roleCode) {}

    /**
     * Loads the previously remembered Staff ID and role code if present.
     */
    public Optional<RememberedProfile> load() {
        String staffId = preferences.get(KEY_STAFF_ID, "").trim();
        String roleCode = preferences.get(KEY_ROLE_CODE, "").trim();
        if (staffId.isEmpty() && roleCode.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new RememberedProfile(staffId, roleCode));
    }

    /**
     * Saves non-sensitive Staff ID and role code locally when "Remember this profile" is enabled.
     */
    public void save(String staffId, String roleCode) {
        String cleanStaffId = staffId == null ? "" : staffId.trim().toUpperCase(Locale.ROOT);
        String cleanRoleCode = roleCode == null ? "" : roleCode.trim().toUpperCase(Locale.ROOT);
        if (cleanStaffId.isEmpty()) {
            clear();
            return;
        }
        preferences.put(KEY_STAFF_ID, cleanStaffId);
        preferences.put(KEY_ROLE_CODE, cleanRoleCode);
        flushSafely();
    }

    /**
     * Clears any saved remembered profile when the user unchecks "Remember this profile".
     */
    public void clear() {
        preferences.remove(KEY_STAFF_ID);
        preferences.remove(KEY_ROLE_CODE);
        flushSafely();
    }

    private void flushSafely() {
        try {
            preferences.flush();
        } catch (BackingStoreException ignored) {
            // Non-fatal: login still succeeds even if OS preferences cannot flush
        }
    }
}
