package com.cartati.switching.routing;

import com.cartati.common.status.RefusalCode;
import com.cartati.switching.routing.exception.UnknownBinException;
import com.cartati.switching.routing.service.BinRoutingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "management.tracing.enabled=false"
})
@Testcontainers
class BinRoutingIntegrationTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private BinRoutingService routingService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanFixtures() {
        jdbcTemplate.update("DELETE FROM bin_routes");
        jdbcTemplate.update("DELETE FROM issuers");
    }

    @Test
    void routesAnActiveBinToItsActiveIssuer() {
        UUID issuerId = insertIssuer("issuer-a", "http://issuer-a", true);
        insertRoute("497010", issuerId, true);

        var route = routingService.route("497010");

        assertThat(route.issuerId()).isEqualTo(issuerId);
        assertThat(route.baseUrl()).isEqualTo("http://issuer-a");
        assertThat(route.timeoutMs()).isEqualTo(2000);
    }

    @Test
    void routesPrepaidAndVirtualBinsToTheSameIssuerAsTheClassicBin() {
        UUID issuerId = insertIssuer("team-c-issuer", "http://issuer-service:8087", true);
        insertRoute("497010", issuerId, true);
        insertRoute("497011", issuerId, true);
        insertRoute("497012", issuerId, true);

        var prepaidRoute = routingService.route("497011");
        var virtualRoute = routingService.route("497012");

        assertThat(prepaidRoute.issuerId()).isEqualTo(issuerId);
        assertThat(prepaidRoute.baseUrl()).isEqualTo("http://issuer-service:8087");
        assertThat(virtualRoute.issuerId()).isEqualTo(issuerId);
        assertThat(virtualRoute.baseUrl()).isEqualTo("http://issuer-service:8087");
    }

    @Test
    void refusesAnUnknownBinWithCarteInconnue() {
        assertThatThrownBy(() -> routingService.route("497999"))
                .isInstanceOf(UnknownBinException.class)
                .extracting("refusalCode")
                .isEqualTo(RefusalCode.CARTE_INCONNUE);
    }

    @Test
    void refusesARouteWhenTheIssuerIsInactive() {
        UUID issuerId = insertIssuer("issuer-inactive", "http://issuer-inactive", false);
        insertRoute("497011", issuerId, true);

        assertThatThrownBy(() -> routingService.route("497011"))
                .isInstanceOf(UnknownBinException.class)
                .extracting("refusalCode")
                .isEqualTo(RefusalCode.CARTE_INCONNUE);
    }

    @Test
    void rejectsMalformedBinBeforeQueryingTheDatabase() {
        assertThatThrownBy(() -> routingService.route("49701"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("binPrefix must contain exactly 6 digits");
    }

    private UUID insertIssuer(String name, String baseUrl, boolean active) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO issuers (id, name, base_url, timeout_ms, active) VALUES (?, ?, ?, ?, ?)",
                id, name, baseUrl, 2000, active);
        return id;
    }

    private void insertRoute(String binPrefix, UUID issuerId, boolean active) {
        jdbcTemplate.update(
                "INSERT INTO bin_routes (bin_prefix, issuer_id, active) VALUES (?, ?, ?)",
                binPrefix, issuerId, active);
    }
}
