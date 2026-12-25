package com.govipos.common.api;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Immutable configuration for connecting the JavaFX frontend to the GoviPOS FastAPI backend.
 *
 * <p>Resolves the backend base URL and timeouts without hardcoding credentials or environment-
 * specific hostnames. Priority order for base URL:
 * <ol>
 *   <li>JVM system property {@code govipos.api.url}</li>
 *   <li>OS environment variable {@code GOVIPOS_API_URL}</li>
 *   <li>Local git-ignored config files ({@code backend/.env}, {@code .env}, {@code db.properties})</li>
 *   <li>Default {@code http://localhost:8000}</li>
 * </ol>
 */
public record ApiClientConfig(
        String baseUrl,
        Duration connectTimeout,
        Duration requestTimeout
) {
    
    public static final String DEFAULT_BASE_URL = "http://localhost:8000";    // Default backend server URL

    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(5);
    public static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(8);

    private static final String BASE_URL_PROP = "govipos.api.url";
    private static final String BASE_URL_ENV = "GOVIPOS_API_URL";
    private static final String TIMEOUT_PROP = "govipos.api.timeout.seconds";
    private static final String TIMEOUT_ENV = "GOVIPOS_API_TIMEOUT_SECONDS";

    public ApiClientConfig {
        baseUrl = normalizeBaseUrl(baseUrl);
        connectTimeout = connectTimeout == null || connectTimeout.isNegative() || connectTimeout.isZero()
                ? DEFAULT_CONNECT_TIMEOUT
                : connectTimeout;
        requestTimeout = requestTimeout == null || requestTimeout.isNegative() || requestTimeout.isZero()
                ? DEFAULT_REQUEST_TIMEOUT
                : requestTimeout;
    }

    /**
     * Loads configuration from system properties, environment variables, and local config files.
     */
    public static ApiClientConfig loadDefault() {
        return loadFrom(List.of(
                Path.of("backend", ".env"),
                Path.of(".env"),
                Path.of("db.properties")
        ));
    }

    /**
     * Loads configuration using the provided candidate config file paths (useful for tests).
     */
    public static ApiClientConfig loadFrom(List<Path> configFiles) {
        String resolvedUrl = resolveSetting(BASE_URL_PROP, BASE_URL_ENV, configFiles);
        String resolvedTimeout = resolveSetting(TIMEOUT_PROP, TIMEOUT_ENV, configFiles);

        Duration connectTimeout = DEFAULT_CONNECT_TIMEOUT;
        Duration requestTimeout = DEFAULT_REQUEST_TIMEOUT;
        if (resolvedTimeout != null) {
            try {
                long seconds = Long.parseLong(resolvedTimeout);
                if (seconds > 0) {
                    connectTimeout = Duration.ofSeconds(Math.min(seconds, 10));
                    requestTimeout = Duration.ofSeconds(seconds);
                }
            } catch (NumberFormatException ignored) {
                // Keep safe default timeouts when value is not a valid integer
            }
        }

        return new ApiClientConfig(
                resolvedUrl != null ? resolvedUrl : DEFAULT_BASE_URL,
                connectTimeout,
                requestTimeout
        );
    }

    /**
     * Creates a config for an explicit base URL with default timeouts.
     */
    public static ApiClientConfig of(String baseUrl) {
        return new ApiClientConfig(baseUrl, DEFAULT_CONNECT_TIMEOUT, DEFAULT_REQUEST_TIMEOUT);
    }

    /**
     * Creates a config for an explicit base URL and custom timeouts.
     */
    public static ApiClientConfig of(String baseUrl, Duration connectTimeout, Duration requestTimeout) {
        return new ApiClientConfig(baseUrl, connectTimeout, requestTimeout);
    }

    /**
     * Resolves an endpoint path (e.g., {@code "/health"}) against the configured base URL.
     */
    public URI resolveUri(String endpointPath) {
        Objects.requireNonNull(endpointPath, "endpointPath must not be null");
        String trimmed = endpointPath.trim();
        String normalizedPath = trimmed.startsWith("/") ? trimmed : "/" + trimmed;
        return URI.create(baseUrl + normalizedPath);
    }

    private static String normalizeBaseUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return DEFAULT_BASE_URL;
        }
        String cleaned = stripOptionalQuotes(rawUrl.trim());
        while (cleaned.endsWith("/")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        return cleaned.isEmpty() ? DEFAULT_BASE_URL : cleaned;
    }

    private static String resolveSetting(String sysPropKey, String envKey, List<Path> configFiles) {
        String sysVal = System.getProperty(sysPropKey);
        if (sysVal != null && !sysVal.isBlank()) {
            return stripOptionalQuotes(sysVal.trim());
        }

        String envVal = System.getenv(envKey);
        if (envVal != null && !envVal.isBlank()) {
            return stripOptionalQuotes(envVal.trim());
        }

        if (configFiles != null) {
            for (Path path : configFiles) {
                String fileVal = readKeyFromFile(path, envKey, sysPropKey);
                if (fileVal != null && !fileVal.isBlank()) {
                    return fileVal;
                }
            }
        }
        return null;
    }

    private static String readKeyFromFile(Path filePath, String... keys) {
        if (filePath == null || !Files.isRegularFile(filePath)) {
            return null;
        }
        try {
            for (String line : Files.readAllLines(filePath, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                int eqIndex = trimmed.indexOf('=');
                if (eqIndex <= 0) {
                    continue;
                }
                String foundKey = trimmed.substring(0, eqIndex).trim();
                for (String targetKey : keys) {
                    if (foundKey.equals(targetKey)) {
                        String rawVal = trimmed.substring(eqIndex + 1).trim();
                        if (!rawVal.isEmpty()) {
                            return stripOptionalQuotes(rawVal);
                        }
                    }
                }
            }
        } catch (IOException ignored) {
            // Gracefully fall back if a local file cannot be read
        }
        return null;
    }

    private static String stripOptionalQuotes(String value) {
        if (value.length() >= 2
                && ((value.startsWith("\"") && value.endsWith("\""))
                || (value.startsWith("'") && value.endsWith("'")))) {
            return value.substring(1, value.length() - 1).trim();
        }
        return value;
    }
}
