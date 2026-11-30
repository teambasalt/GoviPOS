package com.govipos.inventory.db;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Loads cloud database and FastAPI endpoint credentials from a git-ignored {@code db.properties}
 * or {@code .env} file with fallback to OS environment variables.
 */
public final class CloudDatabaseConfig {

    private static final Path DEFAULT_PROPERTIES_PATH = Path.of("db.properties");
    private static final Path DEFAULT_ENV_PATH = Path.of(".env");

    private final String apiBaseUrl;
    private final String apiKey;
    private final String postgresJdbcUrl;
    private final String postgresUser;
    private final String postgresPassword;
    private final int timeoutSeconds;

    public CloudDatabaseConfig(
            String apiBaseUrl,
            String apiKey,
            String postgresJdbcUrl,
            String postgresUser,
            String postgresPassword,
            int timeoutSeconds
    ) {
        this.apiBaseUrl = apiBaseUrl != null ? apiBaseUrl.trim() : "";
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.postgresJdbcUrl = postgresJdbcUrl != null ? postgresJdbcUrl.trim() : "";
        this.postgresUser = postgresUser != null ? postgresUser.trim() : "";
        this.postgresPassword = postgresPassword != null ? postgresPassword.trim() : "";
        this.timeoutSeconds = timeoutSeconds > 0 ? timeoutSeconds : 5;
    }

    public static CloudDatabaseConfig loadDefault() {
        return loadFromFiles(DEFAULT_PROPERTIES_PATH, DEFAULT_ENV_PATH);
    }

    public static CloudDatabaseConfig loadFromFiles(Path propertiesPath, Path envPath) {
        Properties props = new Properties();
        if (propertiesPath != null && Files.isRegularFile(propertiesPath)) {
            try (InputStream in = new FileInputStream(propertiesPath.toFile())) {
                props.load(in);
            } catch (IOException ignored) {
                // Fall back to .env or environment variables
            }
        }
        if (envPath != null && Files.isRegularFile(envPath)) {
            try {
                for (String line : Files.readAllLines(envPath)) {
                    String trimmed = line.trim();
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                        continue;
                    }
                    int eq = trimmed.indexOf('=');
                    if (eq > 0) {
                        String key = trimmed.substring(0, eq).trim();
                        String value = trimmed.substring(eq + 1).trim();
                        if ((value.startsWith("\"") && value.endsWith("\""))
                                || (value.startsWith("'") && value.endsWith("'"))) {
                            value = value.substring(1, value.length() - 1);
                        }
                        props.putIfAbsent(key, value);
                    }
                }
            } catch (IOException ignored) {
                // Fall back to environment variables
            }
        }

        String apiBaseUrl = resolve(props, "govipos.cloud.api.url", "GOVIPOS_CLOUD_API_URL", "http://localhost:8000/api/v1");
        String apiKey = resolve(props, "govipos.cloud.api.key", "GOVIPOS_CLOUD_API_KEY", "");
        String pgUrl = resolve(props, "govipos.postgres.url", "GOVIPOS_POSTGRES_URL",
                "jdbc:postgresql://localhost:5432/govipos_cloud");
        String pgUser = resolve(props, "govipos.postgres.user", "GOVIPOS_POSTGRES_USER", "govipos_admin");
        String pgPassword = resolve(props, "govipos.postgres.password", "GOVIPOS_POSTGRES_PASSWORD", "");
        String timeoutStr = resolve(props, "govipos.cloud.timeout.seconds", "GOVIPOS_CLOUD_TIMEOUT_SECONDS", "5");

        int timeout = 5;
        try {
            timeout = Integer.parseInt(timeoutStr);
        } catch (NumberFormatException ignored) {
            // Keep default 5s
        }

        return new CloudDatabaseConfig(apiBaseUrl, apiKey, pgUrl, pgUser, pgPassword, timeout);
    }

    private static String resolve(Properties props, String propKey, String envKey, String defaultValue) {
        String val = props.getProperty(propKey);
        if (val != null && !val.isBlank()) {
            return val;
        }
        val = props.getProperty(envKey);
        if (val != null && !val.isBlank()) {
            return val;
        }
        String envVal = System.getenv(envKey);
        if (envVal != null && !envVal.isBlank()) {
            return envVal;
        }
        return defaultValue;
    }

    public String apiBaseUrl() {
        return apiBaseUrl;
    }

    public String apiKey() {
        return apiKey;
    }

    public String postgresJdbcUrl() {
        return postgresJdbcUrl;
    }

    public String postgresUser() {
        return postgresUser;
    }

    public String postgresPassword() {
        return postgresPassword;
    }

    public int timeoutSeconds() {
        return timeoutSeconds;
    }

    public boolean isCloudConfigured() {
        return !apiBaseUrl.isBlank();
    }
}
