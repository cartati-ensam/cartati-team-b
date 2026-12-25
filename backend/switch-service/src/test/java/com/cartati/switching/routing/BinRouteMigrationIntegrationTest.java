package com.cartati.switching.routing;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class BinRouteMigrationIntegrationTest {

    private static final String ISSUER_BASE_URL = "http://issuer-service:8087";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void freshDatabaseGetsOneIssuerAndAllThreeProductRoutes() {
        migrateAll(postgres);
        JdbcTemplate jdbc = jdbc(postgres);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM issuers", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bin_routes", Integer.class))
                .isEqualTo(3);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(DISTINCT issuer_id) FROM bin_routes", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT base_url FROM issuers WHERE id = (SELECT issuer_id FROM bin_routes WHERE bin_prefix = '497010')",
                String.class))
                .isEqualTo(ISSUER_BASE_URL);
    }

    @Test
    void existingClassicRouteIsReusedWithoutCreatingAnotherIssuer() {
        PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:16-alpine");
        database.start();
        try {
            migrateThroughV8(database);
            JdbcTemplate jdbc = jdbc(database);
            UUID issuerId = UUID.randomUUID();
            jdbc.update(
                    "INSERT INTO issuers (id, name, base_url, timeout_ms, active) VALUES (?, ?, ?, ?, ?)",
                    issuerId, "existing-team-c-issuer", ISSUER_BASE_URL, 2000, true);
            jdbc.update(
                    "INSERT INTO bin_routes (bin_prefix, issuer_id, active) VALUES (?, ?, ?)",
                    "497010", issuerId, true);

            migrateAll(database);

            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM issuers", Integer.class))
                    .isEqualTo(1);
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM bin_routes WHERE issuer_id = ?", Integer.class, issuerId))
                    .isEqualTo(3);
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM bin_routes WHERE bin_prefix IN ('497010', '497011', '497012')",
                    Integer.class))
                    .isEqualTo(3);
        } finally {
            database.stop();
        }
    }

    private static JdbcTemplate jdbc(PostgreSQLContainer<?> database) {
        return new JdbcTemplate(new DriverManagerDataSource(
                database.getJdbcUrl(), database.getUsername(), database.getPassword()));
    }

    private static void migrateThroughV8(PostgreSQLContainer<?> database) {
        flyway(database).target("8").load().migrate();
    }

    private static void migrateAll(PostgreSQLContainer<?> database) {
        flyway(database).load().migrate();
    }

    private static org.flywaydb.core.api.configuration.FluentConfiguration flyway(
            PostgreSQLContainer<?> database) {
        return Flyway.configure()
                .dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
                .locations("classpath:db/migration/routing", "classpath:db/migration/clearing")
                .outOfOrder(true)
                .placeholders(Map.of("issuerBaseUrl", ISSUER_BASE_URL));
    }
}
