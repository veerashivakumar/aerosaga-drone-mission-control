package com.aerosaga.dronemissioncontrol;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;

import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.testing.TestWorkflowEnvironment;

@SpringBootTest(properties = {
        "aerosaga.temporal.local=false",
        "aerosaga.temporal.worker.enabled=true",
        "aerosaga.telemetry.generator.enabled=false",
        "aerosaga.telemetry.offline-threshold-seconds=1",
        "aerosaga.telemetry.reconnection-timeout-seconds=3",
        "spring.datasource.url=jdbc:h2:mem:low_battery_compensation;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "server.port=0"
})
@Import(LowBatteryCompensationIntegrationTests.TemporalTestConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class LowBatteryCompensationIntegrationTests {

    @Autowired
    private MissionController missionController;

    @Autowired
    private DroneController droneController;

    @Autowired
    private MissionStateService missionStateService;

    @Test
    void lowBatteryTelemetrySignalsReturnToBaseAndPersistsMissionCompletion()
            throws InterruptedException {
        String droneId = "DRONE-021";
        String destination = "Compensation Test " + UUID.randomUUID();
        Map<String, String> createdMission =
                missionController.createMission(Map.of(
                        "droneId", droneId,
                        "destination", destination));
        String missionId = createdMission.get("missionId");

        droneController.receiveTelemetry(Map.of(
                "droneId", droneId,
                "latitude", 17.385,
                "longitude", 78.4867,
                "altitude", 100.0,
                "batteryPercent", 15.0));

        awaitMissionStatus(
                missionId, "RETURNING_TO_BASE", Duration.ofSeconds(20));
        droneController.signalSimulatedMissionArrival(
                droneId, missionId, "RETURN_TO_BASE");
        awaitMissionStatus(missionId, "COMPLETED", Duration.ofSeconds(10));
        assertEquals(
                "COMPLETED",
                missionStateService.getMission(missionId).get("status"));
    }

    @Test
    void reconnectionResumesPausedDeliveryAndPersistsCompletion()
            throws InterruptedException {
        String missionId = createMission("DRONE-022");
        awaitMissionStatus(missionId, "IN_PROGRESS", Duration.ofSeconds(10));
        sendStaleTelemetry("DRONE-022");
        droneController.markStaleDronesOffline();
        awaitMissionStatus(missionId, "PAUSED", Duration.ofSeconds(5));

        droneController.receiveTelemetry(telemetry("DRONE-022", 80.0));

        awaitMissionStatus(missionId, "IN_PROGRESS", Duration.ofSeconds(5));
        droneController.signalSimulatedMissionArrival(
                "DRONE-022", missionId, "DELIVERY");
        awaitMissionStatus(missionId, "RETURNING_TO_BASE", Duration.ofSeconds(10));
        droneController.signalSimulatedMissionArrival(
                "DRONE-022", missionId, "RETURN_TO_BASE");
        awaitMissionStatus(missionId, "COMPLETED", Duration.ofSeconds(20));
        assertEquals(
                "COMPLETED",
                missionStateService.getMission(missionId).get("status"));
    }

    @Test
    void reconnectionTimeoutReturnsDroneToBaseAndPersistsCompletion()
            throws InterruptedException {
        String missionId = createMission("DRONE-023");
        awaitMissionStatus(missionId, "IN_PROGRESS", Duration.ofSeconds(10));
        sendStaleTelemetry("DRONE-023");
        droneController.markStaleDronesOffline();
        awaitMissionStatus(missionId, "PAUSED", Duration.ofSeconds(5));

        awaitMissionStatus(
                missionId, "RETURNING_TO_BASE", Duration.ofSeconds(10));
        droneController.signalSimulatedMissionArrival(
                "DRONE-023", missionId, "RETURN_TO_BASE");
        awaitMissionStatus(missionId, "COMPLETED", Duration.ofSeconds(20));
        assertEquals(
                "COMPLETED",
                missionStateService.getMission(missionId).get("status"));
    }

    private String createMission(String droneId) {
        Map<String, String> createdMission = missionController.createMission(
                Map.of(
                        "droneId", droneId,
                        "destination", "Recovery Test " + UUID.randomUUID()));
        return createdMission.get("missionId");
    }

    private void sendStaleTelemetry(String droneId) {
        Map<String, Object> staleTelemetry = telemetry(droneId, 80.0);
        staleTelemetry.put(
                "timestamp", Instant.now().minusSeconds(60).toString());
        droneController.receiveTelemetry(staleTelemetry);
    }

    private Map<String, Object> telemetry(
            String droneId, double batteryPercent) {
        return new java.util.LinkedHashMap<>(Map.of(
                "droneId", droneId,
                "latitude", 17.385,
                "longitude", 78.4867,
                "altitude", 100.0,
                "batteryPercent", batteryPercent));
    }

    private void awaitMissionStatus(
            String missionId,
            String expectedStatus,
            Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        String currentStatus = null;
        while (System.nanoTime() < deadline) {
            currentStatus = missionStateService
                    .getMission(missionId).get("status");
            if (expectedStatus.equals(currentStatus)) {
                return;
            }
            Thread.sleep(50);
        }
        assertEquals(expectedStatus, currentStatus);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TemporalTestConfig {

        @Bean(destroyMethod = "close")
        TestWorkflowEnvironment temporalTestEnvironment() {
            return TestWorkflowEnvironment.newInstance();
        }

        @Bean
        @Primary
        WorkflowServiceStubs testWorkflowServiceStubs(
                TestWorkflowEnvironment environment) {
            return environment.getWorkflowServiceStubs();
        }
    }
}
