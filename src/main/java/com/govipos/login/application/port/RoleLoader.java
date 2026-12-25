package com.govipos.login.application.port;

import com.govipos.login.domain.model.RoleOption;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Application port decoupling the Login UI from backend HTTP role-loading details.
 *
 * <p>Allows {@code LoginController} to fetch staff roles asynchronously without
 * depending directly on {@code HttpClient} or JSON serialization.
 */
@FunctionalInterface
public interface RoleLoader {

    /**
     * Fetches the available staff roles asynchronously from the backend API.
     *
     * @return a {@link CompletableFuture} completing with the role list (possibly empty)
     *         or failing with {@link com.govipos.common.api.ApiException}
     */
    CompletableFuture<List<RoleOption>> loadRolesAsync();
}
