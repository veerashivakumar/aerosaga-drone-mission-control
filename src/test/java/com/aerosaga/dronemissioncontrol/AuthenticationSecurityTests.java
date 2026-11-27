package com.aerosaga.dronemissioncontrol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.CookieManager;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "aerosaga.temporal.local=false",
                "aerosaga.temporal.worker.enabled=false",
                "aerosaga.security.oidc.enabled=false",
                "aerosaga.telemetry.api-key=test-telemetry-key",
                "spring.datasource.url=jdbc:h2:mem:authentication_security;DB_CLOSE_DELAY=-1",
                "spring.jpa.hibernate.ddl-auto=create-drop"
        })
class AuthenticationSecurityTests {

    @Value("${local.server.port}")
    private int port;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(java.time.Duration.ofSeconds(3))
            .cookieHandler(new CookieManager())
            .build();

    @Test
    void reportsOidcDisabledWithDirectDemoAccessEnabled() throws Exception {
        HttpResponse<String> statusResponse = get("/api/auth/status");
        HttpResponse<String> dronesResponse = get("/api/drones");
        HttpResponse<String> simulationStatus =
                get("/api/simulation/status");

        assertEquals(200, statusResponse.statusCode());
        assertTrue(statusResponse.body().contains("\"oidcEnabled\":false"));
        assertTrue(statusResponse.body().contains("\"demoEnabled\":true"));
        assertEquals(200, dronesResponse.statusCode());
        assertEquals(200, simulationStatus.statusCode());
    }

    @Test
    void demoLoginCreatesAClearlyMarkedOperatorSession() throws Exception {
        HttpRequest demoRequest = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/auth/demo"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {
                          "username": "operator@aerosaga.demo",
                          "password": "demo-password"
                        }
                        """))
                .build();
        HttpResponse<String> demoResponse =
                httpClient.send(demoRequest, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, demoResponse.statusCode());
        assertTrue(demoResponse.body().contains("\"authenticationMode\":\"DEMO\""));

        HttpResponse<String> meResponse = get("/api/auth/me");
        HttpResponse<String> dronesResponse = get("/api/drones");
        assertEquals(200, meResponse.statusCode());
        assertTrue(meResponse.body().contains("demo-operator"));
        assertEquals(200, dronesResponse.statusCode());
    }

    @Test
    void demoLoginPermitsDirectAccessWithoutRequiringCredentials() throws Exception {
        HttpRequest demoRequest = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/auth/demo"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build();
        HttpResponse<String> demoResponse =
                httpClient.send(demoRequest, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, demoResponse.statusCode());
        assertTrue(demoResponse.body().contains("\"authenticationMode\":\"DEMO\""));
    }

    @Test
    void issuesCsrfTokenForTheSpa() throws Exception {
        HttpResponse<String> response = get("/api/auth/csrf");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"token\""));
    }

    @Test
    void allowsDirectTelemetryAccessInDemoMode()
            throws Exception {
        assertEquals(200, postTelemetry(null).statusCode());
        assertEquals(200, postTelemetry("test-telemetry-key").statusCode());
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .timeout(java.time.Duration.ofSeconds(3))
                .GET()
                .build();
        return httpClient.send(
                request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postTelemetry(String apiKey)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(
                        "http://127.0.0.1:" + port + "/api/telemetry"))
                .timeout(java.time.Duration.ofSeconds(3))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {
                          "droneId": "DRONE-001",
                          "latitude": 17.385,
                          "longitude": 78.4867,
                          "altitude": 100,
                          "batteryPercent": 85
                        }
                        """));
        if (apiKey != null) {
            request.header(
                    TelemetryApiKeyFilter.HEADER_NAME, apiKey);
        }
        return httpClient.send(
                request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
