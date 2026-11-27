package com.aerosaga.dronemissioncontrol;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class MockTelemetryGeneratorTests {

    @Test
    void senderIsNotRegisteredWithoutExplicitOptIn() {
        new ApplicationContextRunner()
                .withUserConfiguration(TelemetryGeneratorTestConfiguration.class)
                .run(context -> assertTrue(
                        context.getBeansOfType(
                                MockTelemetryGenerator.class).isEmpty()));
    }

    @Test
    void acceptsExplicitBackendAndPort() {
        MockTelemetryGenerator generator = new MockTelemetryGenerator(
                "http://127.0.0.1:18081/api/telemetry",
                "test-api-key",
                new RestTemplate());

        assertDoesNotThrow(generator::validateTarget);
    }

    @Test
    void refusesMissingOrUnqualifiedTarget() {
        MockTelemetryGenerator missing = new MockTelemetryGenerator(
                "",
                "test-api-key",
                new RestTemplate());
        MockTelemetryGenerator noExplicitPort = new MockTelemetryGenerator(
                "http://localhost/api/telemetry",
                "test-api-key",
                new RestTemplate());
        MockTelemetryGenerator missingApiKey = new MockTelemetryGenerator(
                "http://127.0.0.1:18081/api/telemetry",
                "",
                new RestTemplate());
        MockTelemetryGenerator insecureRemoteTarget =
                new MockTelemetryGenerator(
                        "http://telemetry.example.com:8080/api/telemetry",
                        "test-api-key",
                        new RestTemplate());

        assertThrows(IllegalStateException.class, missing::validateTarget);
        assertThrows(IllegalStateException.class,
                noExplicitPort::validateTarget);
        assertThrows(IllegalStateException.class,
                missingApiKey::validateTarget);
        assertThrows(IllegalStateException.class,
                insecureRemoteTarget::validateTarget);
    }

    @Test
    void postsEveryDroneOnlyToTheExplicitTestTarget() {
        String targetUrl = "http://127.0.0.1:18081/api/telemetry";
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server =
                MockRestServiceServer.createServer(restTemplate);
        server.expect(ExpectedCount.times(50), requestTo(targetUrl))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(
                        TelemetryApiKeyFilter.HEADER_NAME, "test-api-key"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        MockTelemetryGenerator generator =
                new MockTelemetryGenerator(
                        targetUrl, "test-api-key", restTemplate);

        generator.validateTarget();
        generator.generateTelemetry();
        server.verify();
    }

    @Configuration(proxyBeanMethods = false)
    @Import(MockTelemetryGenerator.class)
    static class TelemetryGeneratorTestConfiguration {
    }
}
