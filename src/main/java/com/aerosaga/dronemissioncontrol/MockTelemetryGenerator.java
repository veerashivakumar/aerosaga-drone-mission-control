
package com.aerosaga.dronemissioncontrol;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

@Component
@ConditionalOnProperty(
        prefix = "aerosaga.telemetry.generator",
        name = "enabled",
        havingValue = "true")
public class MockTelemetryGenerator {

    private static final Logger logger =
            LoggerFactory.getLogger(MockTelemetryGenerator.class);

    private final RestTemplate restTemplate;
    private final String targetUrl;
    private final String apiKey;
    private final Map<String, SimulatedDrone> simulatedDrones =
            new ConcurrentHashMap<>();

    @Autowired
    public MockTelemetryGenerator(
            @Value("${aerosaga.telemetry.target-url:}") String targetUrl,
            @Value("${aerosaga.telemetry.api-key:}") String apiKey) {
        this(targetUrl, apiKey, new RestTemplate());
    }

    MockTelemetryGenerator(
            String targetUrl,
            String apiKey,
            RestTemplate restTemplate) {
        this.targetUrl = targetUrl;
        this.apiKey = apiKey;
        this.restTemplate = restTemplate;
    }

    @PostConstruct
    void validateTarget() {
        try {
            URI target = URI.create(targetUrl);
            if (!("http".equalsIgnoreCase(target.getScheme())
                    || "https".equalsIgnoreCase(target.getScheme()))
                    || target.getHost() == null
                    || target.getPort() < 1
                    || !target.getPath().endsWith("/api/telemetry")
                    || (("http".equalsIgnoreCase(target.getScheme())
                            && !isLoopbackHost(target.getHost()))
                    || apiKey.isBlank())) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Mock telemetry is enabled, but "
                            + "AEROSAGA_TELEMETRY_TARGET_URL must be an "
                            + "HTTPS URL (or loopback HTTP URL) with an "
                            + "explicit port and /api/telemetry path, and "
                            + "AEROSAGA_TELEMETRY_API_KEY must be configured.",
                    exception);
        }
        logger.info("Mock telemetry target configured as {}", targetUrl);
    }

    private boolean isLoopbackHost(String host) {
        return "localhost".equalsIgnoreCase(host)
                || "127.0.0.1".equals(host)
                || "::1".equals(host);
    }

    @Scheduled(initialDelay = 10000, fixedDelay = 5000)
    public void generateTelemetry() {
        int sentCount = 0;
        Instant now = Instant.now();

        for (int droneNumber = 1; droneNumber <= 50; droneNumber++) {
            String droneId = String.format("DRONE-%03d", droneNumber);
            SimulatedDrone drone = simulatedDrones.computeIfAbsent(
                    droneId,
                    ignored -> new SimulatedDrone(
                            Integer.parseInt(droneId.substring(6))));
            Map<String, Object> telemetry = drone.sample(droneId, now);

            try {
                HttpHeaders headers = new HttpHeaders();
                headers.set(TelemetryApiKeyFilter.HEADER_NAME, apiKey);
                restTemplate.postForEntity(
                        targetUrl,
                        new HttpEntity<>(telemetry, headers),
                        Map.class);
                sentCount++;
            } catch (RestClientException e) {
                logger.warn("Telemetry failed for {}: {}", droneId,
                        e.getMessage());
            }
        }

        if (sentCount == 50) {
            logger.info("Mock telemetry sent for all 50 drones");
        } else {
            logger.warn("Mock telemetry reached {}/50 drones", sentCount);
        }
    }

    private static final class SimulatedDrone {
        private static final double BASE_LATITUDE = 17.385;
        private static final double BASE_LONGITUDE = 78.4867;
        private static final double METERS_PER_DEGREE = 111_320.0;
        private final double radiusMeters;
        private double phase;
        private double battery = 85.0;
        private Instant lastUpdated;

        private SimulatedDrone(int droneNumber) {
            radiusMeters = 20 + droneNumber % 5 * 5;
            phase = droneNumber * 2.399963229728653;
            lastUpdated = Instant.now();
        }

        private synchronized Map<String, Object> sample(
                String droneId, Instant timestamp) {
            double elapsedSeconds = Math.max(
                    0,
                    Duration.between(lastUpdated, timestamp).toMillis()
                            / 1000.0);
            phase += elapsedSeconds * 0.03;
            battery = Math.max(0, battery - elapsedSeconds * 0.002);
            lastUpdated = timestamp;

            double angle = phase % (Math.PI * 2);
            double latitude = BASE_LATITUDE
                    + Math.cos(angle) * radiusMeters / METERS_PER_DEGREE;
            double longitude = BASE_LONGITUDE
                    + Math.sin(angle) * radiusMeters
                            / (METERS_PER_DEGREE
                                    * Math.cos(Math.toRadians(BASE_LATITUDE)));
            double heading = (Math.toDegrees(angle) + 90) % 360;

            Map<String, Object> telemetry = new LinkedHashMap<>();
            telemetry.put("droneId", droneId);
            telemetry.put("latitude", latitude);
            telemetry.put("longitude", longitude);
            telemetry.put("altitude", 20.0);
            telemetry.put("batteryPercent", battery);
            telemetry.put("speedMetersPerSecond", radiusMeters * 0.03);
            telemetry.put("headingDegrees", heading);
            telemetry.put("timestamp", timestamp.toString());
            telemetry.put("telemetrySource", "SIMULATED");
            return telemetry;
        }
    }
}
