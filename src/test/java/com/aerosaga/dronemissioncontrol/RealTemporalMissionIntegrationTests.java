package com.aerosaga.dronemissioncontrol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowStub;

@EnabledIf("isTemporalServerReachable")
@SpringBootTest(properties = {
        "aerosaga.temporal.target=127.0.0.1:7233",
        "aerosaga.temporal.local=false",
        "aerosaga.temporal.task-queue=REAL_INTEGRATION_QUEUE",
        "aerosaga.temporal.worker.enabled=true",
        "aerosaga.telemetry.generator.enabled=false",
        "aerosaga.telemetry.simulator.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:real_temporal_test;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "server.port=0"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RealTemporalMissionIntegrationTests {

    @Autowired
    private MissionController missionController;

    @Autowired
    private DroneController droneController;

    @Autowired
    private MissionStateService missionStateService;

    @Autowired
    private WorkflowClient workflowClient;

    static boolean isTemporalServerReachable() {
        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress("127.0.0.1", 7233), 1000);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Test
    void fullMissionLifecycleExecutesAgainstRunningTemporalServer() throws InterruptedException {
        String droneId = "DRONE-030";
        String destination = "Real Temporal Test Depot " + UUID.randomUUID();
        String packageId = "PKG-REAL-777";

        // 1. Create Mission
        Map<String, String> created = missionController.createMission(Map.of(
                "droneId", droneId,
                "destination", destination,
                "packageId", packageId));

        String missionId = created.get("missionId");
        assertNotNull(missionId);
        String workflowId = "normal-delivery-" + missionId;
        assertEquals(droneId, created.get("droneId"));
        assertEquals(packageId, created.get("packageId"));

        // 2. Verify Temporal workflow is running on the real server
        WorkflowStub workflowStub = workflowClient.newUntypedWorkflowStub(workflowId);
        assertNotNull(workflowStub);

        // 3. Wait for Worker to execute pre-flight, takeoff, in-progress, and en-route activities
        awaitStep(missionId, "EN_ROUTE", Duration.ofSeconds(25));
        awaitStatus(missionId, "IN_PROGRESS", Duration.ofSeconds(25));

        Map<String, String> inFlightState = missionStateService.getMission(missionId);
        assertEquals("IN_PROGRESS", inFlightState.get("status"));
        assertEquals("EN_ROUTE", inFlightState.get("currentStep"));

        // 4. Simulate arrival at destination
        droneController.signalSimulatedMissionArrival(droneId, missionId, "DELIVERY");

        // 5. Verify Package Delivery & Delivery Confirmation activities execute
        // and workflow transitions into RETURNING_TO_BASE
        awaitStatus(missionId, "RETURNING_TO_BASE", Duration.ofSeconds(25));

        Map<String, String> rtbState = missionStateService.getMission(missionId);
        assertEquals("RETURNING_TO_BASE", rtbState.get("status"));
        assertEquals("CONFIRMED", rtbState.get("deliveryResult"));
        assertNotNull(rtbState.get("deliveredAt"));

        // 6. Simulate return-to-base arrival
        droneController.signalSimulatedMissionArrival(droneId, missionId, "RETURN_TO_BASE");

        // 7. Verify Mission reaches final COMPLETED status
        awaitStatus(missionId, "COMPLETED", Duration.ofSeconds(25));

        Map<String, String> finalState = missionStateService.getMission(missionId);
        assertEquals("COMPLETED", finalState.get("status"));
        assertEquals("COMPLETED", finalState.get("currentStep"));

        // 8. Verify Workflow completes in Temporal
        workflowStub.getResult(Void.class);
        assertTrue(true, "Real Temporal workflow execution completed successfully!");
    }

    private void awaitStatus(String missionId, String expectedStatus, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        String currentStatus = null;
        while (System.nanoTime() < deadline) {
            Map<String, String> mission = missionStateService.getMission(missionId);
            if (mission != null) {
                currentStatus = mission.get("status");
                if (expectedStatus.equals(currentStatus)) {
                    return;
                }
            }
            Thread.sleep(100);
        }
        assertEquals(expectedStatus, currentStatus);
    }

    private void awaitStep(String missionId, String expectedStep, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        String currentStep = null;
        while (System.nanoTime() < deadline) {
            Map<String, String> mission = missionStateService.getMission(missionId);
            if (mission != null) {
                currentStep = mission.get("currentStep");
                if (expectedStep.equals(currentStep)) {
                    return;
                }
            }
            Thread.sleep(100);
        }
        assertEquals(expectedStep, currentStep);
    }
}
