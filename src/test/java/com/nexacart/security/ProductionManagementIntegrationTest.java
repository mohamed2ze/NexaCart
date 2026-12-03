package com.nexacart.security;

import com.nexacart.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@ActiveProfiles({"test", "prod"})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "nexacart.payments.simulator-enabled=false", "nexacart.seed.enabled=false",
        "management.server.port=0", "management.prometheus.metrics.export.enabled=true"
})
class ProductionManagementIntegrationTest extends IntegrationTestBase {

    @Autowired
    private Environment environment;
    @LocalManagementPort
    private int managementPort;
    @LocalServerPort
    private int applicationPort;

    @Test
    void productionExposesProbesButProtectsManagementAndDoesNotExportByDefault() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var health = get(client, managementPort, "/actuator/health", null);
            assertThat(health.statusCode()).isEqualTo(200);
            assertThat(health.body()).doesNotContain("components");
            assertThat(get(client, managementPort, "/actuator/health/liveness", null).statusCode()).isEqualTo(200);
            assertThat(get(client, managementPort, "/actuator/health/readiness", null).statusCode()).isEqualTo(200);
            var anonymous = get(client, managementPort, "/actuator/prometheus", null);
            assertThat(anonymous.statusCode()).isEqualTo(401);
            assertThat(anonymous.body()).contains("UNAUTHORIZED");
            String customer = registerCustomer("metrics-customer@example.com");
            var forbidden = get(client, managementPort, "/actuator/prometheus", customer);
            assertThat(forbidden.statusCode()).isEqualTo(403);
            assertThat(forbidden.body()).contains("ACCESS_DENIED");
            String admin = createAdmin("metrics-admin@example.com");
            assertThat(get(client, managementPort, "/actuator/prometheus", admin).statusCode()).isEqualTo(200);
            for (String endpoint : new String[]{"env", "heapdump", "threaddump", "metrics"}) {
                assertThat(get(client, managementPort, "/actuator/" + endpoint, admin).statusCode()).isEqualTo(404);
            }
            assertThat(get(client, applicationPort, "/actuator/prometheus", admin).statusCode()).isEqualTo(404);
            assertThat(get(client, applicationPort, "/v3/api-docs", null).statusCode()).isEqualTo(404);
            assertThat(get(client, applicationPort, "/swagger-ui.html", null).statusCode()).isEqualTo(404);
            assertThat(get(client, applicationPort, "/swagger-ui/reference/reference.css", null).statusCode())
                    .isEqualTo(404);
        }
        assertThat(environment.getProperty("management.otlp.metrics.export.enabled")).isEqualTo("false");
        assertThat(environment.getProperty("management.tracing.export.otlp.enabled")).isEqualTo("false");
        assertThat(environment.getProperty("logging.structured.format.console")).isEqualTo("ecs");
    }

    private HttpResponse<String> get(HttpClient client, int port, String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
