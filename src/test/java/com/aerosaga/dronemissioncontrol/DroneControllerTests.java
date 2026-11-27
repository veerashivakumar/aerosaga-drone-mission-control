package com.aerosaga.dronemissioncontrol;

import java.util.Map;
import java.time.Instant;
import java.util.LinkedHashMap;
import io.temporal.client.WorkflowClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

class DroneControllerTests {

        @Test
        void reportsDronesWithoutTelemetryAsNeverConnected() {
                DroneController controller = createController();

                Map<String, Object> drone = controller.getDrones().stream()
                                .filter(candidate ->
                                                "DRONE-001".equals(
                                                        candidate.get("id")))
                                .findFirst()
                                .orElseThrow();

                assertEquals("NEVER_CONNECTED", drone.get("connectionStatus"));
                assertEquals("NONE", drone.get("telemetrySource"));
                assertNull(drone.get("batteryPercent"));
                org.junit.jupiter.api.Assertions.assertTrue(
                        drone.containsKey("latitude"));
                org.junit.jupiter.api.Assertions.assertTrue(
                        drone.containsKey("longitude"));
        }

        @Test
        void reportsAll50DronesWithUniqueInitialCoordinates() {
            DroneController controller = createController();

            java.util.List<Map<String, Object>> drones = controller.getDrones();

            assertEquals(50, drones.size());
            assertEquals(
                    50,
                    drones.stream()
                            .map(drone -> drone.get("id"))
                            .distinct()
                            .count());
            for (Map<String, Object> drone : drones) {
                    org.junit.jupiter.api.Assertions.assertTrue(
                            drone.get("latitude") instanceof Number);
                    org.junit.jupiter.api.Assertions.assertTrue(
                            drone.get("longitude") instanceof Number);
                    assertEquals("NEVER_CONNECTED",
                            drone.get("connectionStatus"));
            }
            double minimumSeparationMeters = Double.POSITIVE_INFINITY;
            for (int first = 0; first < drones.size(); first++) {
                    for (int second = first + 1;
                            second < drones.size(); second++) {
                            double latitudeDelta =
                                    ((Number) drones.get(first).get("latitude"))
                                            .doubleValue()
                                    - ((Number) drones.get(second)
                                            .get("latitude")).doubleValue();
                            double longitudeDelta =
                                    ((Number) drones.get(first).get("longitude"))
                                            .doubleValue()
                                    - ((Number) drones.get(second)
                                            .get("longitude")).doubleValue();
                            double eastMeters = longitudeDelta * 111_320.0
                                    * Math.cos(Math.toRadians(17.385));
                            double northMeters = latitudeDelta * 111_320.0;
                            minimumSeparationMeters = Math.min(
                                    minimumSeparationMeters,
                                    Math.hypot(eastMeters, northMeters));
                    }
            }
            org.junit.jupiter.api.Assertions.assertTrue(
                    minimumSeparationMeters >= 5.5,
                    "Initial fleet parking bays should have realistic separation at the depot");
            for (Map<String, Object> drone : drones) {
                double lat = ((Number) drone.get("latitude")).doubleValue();
                double lon = ((Number) drone.get("longitude")).doubleValue();
                double dist = Math.hypot(
                        (lat - DroneCoordinates.BASE_LATITUDE) * 111_320.0,
                        (lon - DroneCoordinates.BASE_LONGITUDE) * 111_320.0 * Math.cos(Math.toRadians(17.385)));
                org.junit.jupiter.api.Assertions.assertTrue(
                        dist <= 100.0,
                        "All idle drones must be grounded at the designated Home Base depot");
                assertEquals(0.0, ((Number) drone.get("altitude")).doubleValue());
                assertEquals(0.0, ((Number) drone.get("speedMetersPerSecond")).doubleValue());
            }
        }

    @Test
    void rejectsInvalidDroneId() {
        MissionStateService missionService =
                mock(MissionStateService.class);
        WebSocketEventService webSocketService =
                mock(WebSocketEventService.class);
        TelemetryRepository repository =
                mock(TelemetryRepository.class);

        DroneController controller = new DroneController(
                missionService, webSocketService, repository,
                mock(WorkflowClient.class));

        Map<String, Object> telemetry = validTelemetry(
                "INVALID", 17.385, 78.4867, 100.0, 80.0);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.receiveTelemetry(telemetry));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());

        verify(repository, never()).save(
                org.mockito.ArgumentMatchers.any(TelemetryEntity.class));
        verify(webSocketService, never()).publishTelemetry(
                org.mockito.ArgumentMatchers.anyMap());
    }

    @Test
    void rejectsBatteryAbove100() {
        DroneController controller = createController();

        Map<String, Object> telemetry = validTelemetry(
                "DRONE-001", 17.385, 78.4867, 100.0, 101.0);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.receiveTelemetry(telemetry));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void rejectsLatitudeOutsideValidRange() {
        DroneController controller = createController();

        Map<String, Object> telemetry = validTelemetry(
                "DRONE-001", 91.0, 78.4867, 100.0, 80.0);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.receiveTelemetry(telemetry));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void persistsAndReturnsTelemetrySourceSpeedAndHeading() {
        TelemetryRepository repository = mock(TelemetryRepository.class);
        MissionStateService missionService =
                mock(MissionStateService.class);
        when(missionService.getMissionForDrone("DRONE-001"))
                .thenReturn(Map.of(
                        "missionId", "mission-persisted",
                        "status", "IN_PROGRESS"));
        DroneController controller = new DroneController(
                missionService,
                mock(WebSocketEventService.class),
                repository,
                mock(WorkflowClient.class));
        Map<String, Object> sample = new LinkedHashMap<>(
                validTelemetry(
                        "DRONE-001", 17.385, 78.4867, 100.0, 80.0));
        sample.put("telemetrySource", "SIMULATED");
        sample.put("speedMetersPerSecond", 6.5);
        sample.put("headingDegrees", 120.0);
        sample.put("missionProgressPercent", 37.5);
        sample.put("currentWaypoint", "DELIVERY_DESTINATION");
        sample.put("flightState", "IN_FLIGHT");

        Map<String, Object> response =
                controller.receiveTelemetry(sample);

        assertEquals("SIMULATED", response.get("telemetrySource"));
        assertEquals(6.5, response.get("speedMetersPerSecond"));
        assertEquals(120.0, response.get("headingDegrees"));
        assertEquals(37.5, response.get("missionProgressPercent"));
        assertEquals("mission-persisted", response.get("missionId"));
        assertEquals("IN_FLIGHT", response.get("flightState"));

        ArgumentCaptor<TelemetryEntity> saved =
                ArgumentCaptor.forClass(TelemetryEntity.class);
        verify(repository).save(saved.capture());
        assertEquals("SIMULATED", saved.getValue().getTelemetrySource());
        assertEquals(6.5, saved.getValue().getSpeedMetersPerSecond());
        assertEquals(120.0, saved.getValue().getHeadingDegrees());
        assertEquals(
                37.5, saved.getValue().getMissionProgressPercent());
        assertEquals("mission-persisted", saved.getValue().getMissionId());
        assertEquals(
                "DELIVERY_DESTINATION",
                saved.getValue().getCurrentWaypoint());
        assertEquals("IN_FLIGHT", saved.getValue().getFlightState());
    }

    @Test
    void fleetUsesCurrentMissionStatusInsteadOfPersistedTelemetryStatus() {
        MissionStateService missionService =
                mock(MissionStateService.class);
        DroneController controller = new DroneController(
                missionService,
                mock(WebSocketEventService.class),
                mock(TelemetryRepository.class),
                mock(WorkflowClient.class));
        when(missionService.getMissionForDrone("DRONE-001"))
                .thenReturn(Map.of(
                        "missionId", "mission-status-refresh",
                        "status", "IN_PROGRESS"));

        controller.receiveTelemetry(validTelemetry(
                "DRONE-001", 17.385, 78.4867, 100.0, 80.0));

        when(missionService.getMissionForDrone("DRONE-001"))
                .thenReturn(Map.of(
                        "missionId", "mission-status-refresh",
                        "status", "COMPLETED"));
        Map<String, Object> drone = controller.getDrones().stream()
                .filter(candidate ->
                        "DRONE-001".equals(candidate.get("id")))
                .findFirst()
                .orElseThrow();

        assertEquals("COMPLETED", drone.get("missionStatus"));
    }

    @Test
    void fleetExposesTheMissionWaypointAndSimulatedFlightProgress() {
        MissionStateService missionService =
                mock(MissionStateService.class);
        when(missionService.getMissionForDrone("DRONE-001"))
                .thenReturn(Map.of(
                        "missionId", "mission-waypoint",
                        "destination", "Zone E",
                        "status", "IN_PROGRESS"));
        DroneController controller = new DroneController(
                missionService,
                mock(WebSocketEventService.class),
                mock(TelemetryRepository.class),
                mock(WorkflowClient.class));
        Map<String, Object> sample = new LinkedHashMap<>(
                validTelemetry(
                        "DRONE-001", 17.385, 78.4867, 20.0, 80.0));
        sample.put("telemetrySource", "SIMULATED");
        sample.put("flightState", "IN_FLIGHT");
        sample.put("missionProgressPercent", 35.0);
        sample.put("currentWaypoint", "DELIVERY_DESTINATION");
        controller.receiveTelemetry(sample);

        Map<String, Object> drone = controller.getDrone("DRONE-001");
        double[] expectedTarget = DroneCoordinates.missionDestination(
                "DRONE-001", "mission-waypoint", "Zone E");
        @SuppressWarnings("unchecked")
        Map<String, Object> waypoint =
                ((java.util.List<Map<String, Object>>) drone.get("waypoints"))
                        .get(0);

        assertEquals("mission-waypoint", drone.get("currentMission"));
        assertEquals(35.0, drone.get("missionProgressPercent"));
        assertEquals("DELIVERY_DESTINATION", drone.get("currentWaypoint"));
        assertEquals("IN_FLIGHT", drone.get("flightState"));
        assertEquals(expectedTarget[0], waypoint.get("latitude"));
        assertEquals(expectedTarget[1], waypoint.get("longitude"));
    }

    @Test
    void fleetReportsLowBatteryUsingBackendThreshold() {
        DroneController controller = createController();

        controller.receiveTelemetry(validTelemetry(
                "DRONE-001", 17.385, 78.4867, 100.0, 15.0));

        Map<String, Object> lowDrone = controller.getDrones().stream()
                .filter(candidate ->
                        "DRONE-001".equals(candidate.get("id")))
                .findFirst()
                .orElseThrow();
        assertEquals(true, lowDrone.get("lowBattery"));

        controller.receiveTelemetry(validTelemetry(
                "DRONE-001", 17.385, 78.4867, 100.0, 21.0));

        Map<String, Object> normalDrone = controller.getDrones().stream()
                .filter(candidate ->
                        "DRONE-001".equals(candidate.get("id")))
                .findFirst()
                .orElseThrow();
        assertEquals(false, normalDrone.get("lowBattery"));
    }

    @Test
    void rejectsNegativeSimulatedSpeed() {
        DroneController controller = createController();
        Map<String, Object> sample = new LinkedHashMap<>(
                validTelemetry(
                        "DRONE-001", 17.385, 78.4867, 100.0, 80.0));
        sample.put("speedMetersPerSecond", -1.0);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.receiveTelemetry(sample));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void rejectsHeadingOutsideTelemetryRange() {
        DroneController controller = createController();
        Map<String, Object> sample = new LinkedHashMap<>(
                validTelemetry(
                        "DRONE-001", 17.385, 78.4867, 100.0, 80.0));
        sample.put("headingDegrees", 361.0);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.receiveTelemetry(sample));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void lowBatteryRequestsMissionReturnToBase() {
        MissionStateService missionService =
                mock(MissionStateService.class);
        WebSocketEventService webSocketService =
                mock(WebSocketEventService.class);
        TelemetryRepository repository =
                mock(TelemetryRepository.class);
        WorkflowClient workflowClient = mock(WorkflowClient.class);
        NormalDeliveryWorkflow workflow = mock(NormalDeliveryWorkflow.class);
        Map<String, String> mission = Map.of(
                "missionId", "mission-low-battery",
                "status", "IN_PROGRESS");
        when(missionService.getMissionForDrone("DRONE-001"))
                .thenReturn(mission);
        when(workflowClient.newWorkflowStub(
                NormalDeliveryWorkflow.class,
                "normal-delivery-mission-low-battery"))
                .thenReturn(workflow);

        DroneController controller = new DroneController(
                missionService, webSocketService, repository, workflowClient);
        ReflectionTestUtils.setField(
                controller, "lowBatteryThresholdPercent", 20.0);

        controller.receiveTelemetry(
                validTelemetry("DRONE-001", 17.385, 78.4867, 100.0, 15.0));

        verify(workflow).requestReturnToBase();
    }

    @Test
    void telemetryTimeoutAndRecoverySignalWorkflowAndUpdateConnection() {
        MissionStateService missionService =
                mock(MissionStateService.class);
        WebSocketEventService webSocketService =
                mock(WebSocketEventService.class);
        TelemetryRepository repository =
                mock(TelemetryRepository.class);
        WorkflowClient workflowClient = mock(WorkflowClient.class);
        NormalDeliveryWorkflow workflow =
                mock(NormalDeliveryWorkflow.class);
        Map<String, String> mission = Map.of(
                "missionId", "mission-reconnect",
                "status", "IN_PROGRESS");
        when(missionService.getMissionForDrone("DRONE-001"))
                .thenReturn(mission);
        when(missionService.getWorkflowType("mission-reconnect"))
                .thenReturn("NORMAL");
        when(workflowClient.newWorkflowStub(
                NormalDeliveryWorkflow.class,
                "normal-delivery-mission-reconnect"))
                .thenReturn(workflow);

        DroneController controller = new DroneController(
                missionService, webSocketService, repository, workflowClient);
        ReflectionTestUtils.setField(
                controller, "offlineThresholdSeconds", 5L);
        ReflectionTestUtils.setField(
                controller, "reconnectionTimeoutSeconds", 30L);

        Map<String, Object> staleTelemetry = new LinkedHashMap<>(
                validTelemetry(
                        "DRONE-001", 17.385, 78.4867, 100.0, 80.0));
        staleTelemetry.put(
                "timestamp", Instant.now().minusSeconds(60).toString());
        controller.receiveTelemetry(staleTelemetry);
        controller.markStaleDronesOffline();

        Map<String, Object> offlineDrone = controller.getDrone("DRONE-001");
        assertEquals("OFFLINE", offlineDrone.get("connectionStatus"));
        verify(workflow).requestOffline(30L);

        controller.receiveTelemetry(
                validTelemetry("DRONE-001", 17.386, 78.487, 100.0, 80.0));

        Map<String, Object> reconnectedDrone =
                controller.getDrone("DRONE-001");
        assertEquals("CONNECTED", reconnectedDrone.get("connectionStatus"));
        verify(workflow).requestReconnected();
    }

    @Test
    void firstFreshTelemetryReconnectsAPausedMissionWithoutPriorSamples() {
        MissionStateService missionService =
                mock(MissionStateService.class);
        Map<String, String> mission = Map.of(
                "missionId", "mission-first-reconnect",
                "status", "PAUSED");
        when(missionService.getMissionForDrone("DRONE-001"))
                .thenReturn(mission);
        when(missionService.getWorkflowType("mission-first-reconnect"))
                .thenReturn("NORMAL");
        NormalDeliveryWorkflow workflow =
                mock(NormalDeliveryWorkflow.class);
        WorkflowClient workflowClient = mock(WorkflowClient.class);
        when(workflowClient.newWorkflowStub(
                NormalDeliveryWorkflow.class,
                "normal-delivery-mission-first-reconnect"))
                .thenReturn(workflow);
        DroneController controller = new DroneController(
                missionService,
                mock(WebSocketEventService.class),
                mock(TelemetryRepository.class),
                workflowClient);

        controller.receiveTelemetry(validTelemetry(
                "DRONE-001", 17.385, 78.4867, 0.0, 80.0));

        verify(workflow).requestReconnected();
    }

    @Test
    void staleTelemetryCacheIsRestoredWhenOfflinePersistenceFails()
            throws InterruptedException {
        TelemetryRepository repository = mock(TelemetryRepository.class);
        DroneController controller = new DroneController(
                mock(MissionStateService.class),
                mock(WebSocketEventService.class),
                repository,
                mock(WorkflowClient.class));
        ReflectionTestUtils.setField(
                controller, "offlineThresholdSeconds", 1L);
        controller.receiveTelemetry(validTelemetry(
                "DRONE-001", 17.385, 78.4867, 100.0, 80.0));
        Thread.sleep(1100);
        doThrow(new IllegalStateException("Database unavailable"))
                .when(repository)
                .save(org.mockito.ArgumentMatchers.any(TelemetryEntity.class));

        assertThrows(
                IllegalStateException.class,
                controller::markStaleDronesOffline);

        assertEquals(
                "CONNECTED",
                controller.getLatestTelemetry("DRONE-001")
                        .get("connectionStatus"));
    }

    private DroneController createController() {
        return new DroneController(
                mock(MissionStateService.class),
                mock(WebSocketEventService.class),
                mock(TelemetryRepository.class),
                mock(WorkflowClient.class));
    }

    private Map<String, Object> validTelemetry(
            String droneId,
            double latitude,
            double longitude,
            double altitude,
            double batteryPercent) {

        return Map.of(
                "droneId", droneId,
                "latitude", latitude,
                "longitude", longitude,
                "altitude", altitude,
                "batteryPercent", batteryPercent);
    }
}