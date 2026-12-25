package com.govipos.login;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.login.application.port.LoginAuthenticator;
import com.govipos.login.application.port.LoginAuthenticator.LoginResult;
import com.govipos.login.domain.model.LoginRequest;
import com.govipos.login.domain.model.StaffRole;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for GoviPOS login domain models and authentication port contract.
 */
class LoginRequestTest {

    @Test
    void validatesMissingRoleStaffIdAndPassword() {
        LoginRequest missingRole = new LoginRequest(null, "EMP-84021", "secret123", true);
        assertEquals("Please select your assigned staff role.", missingRole.validate().orElseThrow());

        LoginRequest missingStaffId = new LoginRequest(StaffRole.CASHIER, "   ", "secret123", true);
        assertEquals("Please enter your Staff ID.", missingStaffId.validate().orElseThrow());

        LoginRequest missingPassword = new LoginRequest(StaffRole.CASHIER, "EMP-84021", "", false);
        assertEquals("Please enter your password.", missingPassword.validate().orElseThrow());
    }

    @Test
    void acceptsValidRequestAndNormalizesStaffId() {
        LoginRequest valid = new LoginRequest(StaffRole.INVENTORY_MANAGER, "  EMP-84021  ", "secret123", true);
        assertTrue(valid.validate().isEmpty());
        assertEquals("EMP-84021", valid.normalizedStaffId());
        assertEquals("Inventory Manager", valid.role().getDisplayName());
    }

    @Test
    void supportsPluggableAuthenticatorPort() {
        LoginAuthenticator stubAuthenticator = request ->
                "EMP-84021".equals(request.normalizedStaffId())
                        ? LoginResult.success("Authenticated", request.role())
                        : LoginResult.failure("Invalid credentials");

        LoginResult ok = stubAuthenticator.authenticate(
                new LoginRequest(StaffRole.BRANCH_MANAGER, "EMP-84021", "pass", true));
        assertTrue(ok.authenticated());
        assertEquals(StaffRole.BRANCH_MANAGER, ok.role());

        LoginResult denied = stubAuthenticator.authenticate(
                new LoginRequest(StaffRole.ADMIN, "EMP-99999", "wrong", false));
        assertFalse(denied.authenticated());
    }
}
