package com.aerosaga.dronemissioncontrol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DroneSimulationServiceTests {

    @Test
    void disabledSimulatorDoesNotPublishTelemetry() {
        DroneController droneController = mock(DroneController.class);
        DroneSimulationService simulator = new DroneSimulationService(
                droneController,
                mock(MissionStateService.class),
                false,
                1000,
                8,
                0.02,
                4);

        simulator.tick();

        assertFalse((Boolean) simulator.getStatus().get("enabled"));
        verify(droneController, never()).ingestSimulatedTelemetry(anyMap());
    }

    @Test
    void simulationEmitsConsistentMovingTelemetryForAnActiveMission() {
        DroneController droneController = mock(DroneController.class);
        when(droneController.getLatestTelemetry(anyString())).thenReturn(null);
        MissionStateService missionStateService =
                mock(MissionStateService.class);
        when(missionStateService.getMissionForDrone("DRONE-001"))
                .thenReturn(Map.of(
                        "missionId", "mission-simulated",
                        "destination", "Zone E",
                        "status", "IN_PROGRESS"));

        DroneSimulationService simulator = new DroneSimulationService(
                droneController,
                missionStateService,
                false,
                1000,
                8,
                0.02,
                4);
        simulator.start();
        Instant firstTick = Instant.parse("2026-01-01T00:00:00Z");
        simulator.tick(firstTick);
        simulator.tick(firstTick.plusSeconds(1));

        ArgumentCaptor<Map<String, Object>> telemetry =
                ArgumentCaptor.forClass(Map.class);
        verify(droneController, org.mockito.Mockito.times(100))
                .ingestSimulatedTelemetry(telemetry.capture());

        List<Map<String, Object>> samples = telemetry.getAllValues();
        Map<String, Object> first = samples.get(0);
        Map<String, Object> second = samples.get(50);
        assertEquals("DRONE-001", first.get("droneId"));
        assertEquals("IN_PROGRESS", second.get("missionStatus"));
        assertTrue(first.get("timestamp") instanceof String);
        assertEquals(20.8, first.get("speedMetersPerSecond"));
        assertTrue(
                !first.get("latitude").equals(second.get("latitude"))
                        || !first.get("longitude").equals(
                                second.get("longitude")));
        assertTrue(
                ((Number) second.get("batteryPercent")).doubleValue()
                        < ((Number) first.get("batteryPercent")).doubleValue());
        assertEquals("DELIVERY_DESTINATION", second.get("currentWaypoint"));
        assertTrue(((Number) second.get("missionProgressPercent"))
                .doubleValue()
                > ((Number) first.get("missionProgressPercent"))
                        .doubleValue());
    }

    @Test
    void idleSimulationEmitsStationaryGroundedTelemetryForTheWholeFleet() {
        DroneController droneController = mock(DroneController.class);
        when(droneController.getLatestTelemetry(anyString())).thenReturn(null);
        DroneSimulationService simulator = new DroneSimulationService(
                droneController,
                mock(MissionStateService.class),
                false,
                1000,
                8,
                0.02,
                4);
        simulator.start();
        Instant firstTick = Instant.parse("2026-01-01T00:00:00Z");

        simulator.tick(firstTick);
        simulator.tick(firstTick.plusSeconds(1));

        ArgumentCaptor<Map<String, Object>> telemetry =
                ArgumentCaptor.forClass(Map.class);
        verify(droneController, org.mockito.Mockito.times(100))
                .ingestSimulatedTelemetry(telemetry.capture());
        List<Map<String, Object>> samples = telemetry.getAllValues();
        Map<String, Object> first = samples.get(0);
        Map<String, Object> second = samples.get(50);

        assertEquals(first.get("latitude"), second.get("latitude"));
        assertEquals(first.get("longitude"), second.get("longitude"));
        assertEquals(((Number) first.get("batteryPercent")).doubleValue() + 0.15,
                ((Number) second.get("batteryPercent")).doubleValue(), 1e-4);
        assertEquals(0.0, first.get("speedMetersPerSecond"));
        assertEquals(0.0, first.get("altitude"));
        assertEquals(50, simulator.getStatus().get("lastTickDroneCount"));
        assertEquals(0, simulator.getStatus().get("lastTickMovedDroneCount"));
        assertEquals("IDLE", first.get("flightState"));
    }

    @Test
    void deliveryArrivalIsSignalledOnlyAfterTheSimulatedDroneReachesTarget() {
        DroneController droneController = mock(DroneController.class);
        when(droneController.getLatestTelemetry(anyString())).thenReturn(null);
        MissionStateService missionStateService =
                mock(MissionStateService.class);
        when(missionStateService.getMissionForDrone("DRONE-001"))
                .thenReturn(Map.of(
                        "missionId", "mission-arrival",
                        "destination", "Zone E",
                        "status", "IN_PROGRESS"));
        DroneSimulationService simulator = new DroneSimulationService(
                droneController,
                missionStateService,
                true,
                1000,
                8,
                0.02,
                4);
        Instant firstTick = Instant.parse("2026-01-01T00:00:00Z");

        simulator.tick(firstTick);

        verify(droneController, never()).signalSimulatedMissionArrival(
                anyString(), anyString(), anyString());
        // Drone moves towards target over flight duration
        simulator.tick(firstTick.plusSeconds(200));

        // Ticks through delivery hover confirmation (4 seconds)
        for (int i = 1; i <= 4; i++) {
            simulator.tick(firstTick.plusSeconds(200 + i));
        }

        verify(droneController).signalSimulatedMissionArrival(
                "DRONE-001", "mission-arrival", "DELIVERY");
        ArgumentCaptor<Map<String, Object>> telemetry =
                ArgumentCaptor.forClass(Map.class);
        verify(droneController, org.mockito.Mockito.atLeastOnce())
                .ingestSimulatedTelemetry(telemetry.capture());
        Map<String, Object> arrival = telemetry.getAllValues().stream()
                .filter(m -> "DRONE-001".equals(m.get("droneId")))
                .reduce((prev, curr) -> curr)
                .orElseThrow();
        double[] target = DroneCoordinates.missionDestination(
                "DRONE-001", "mission-arrival", "Zone E");
        assertEquals(target[0], arrival.get("latitude"));
        assertEquals(target[1], arrival.get("longitude"));
        assertEquals(52.5, arrival.get("missionProgressPercent"));
    }

    @Test
    void returnToBaseArrivalIsSignalledAfterIncrementalMovement() {
        DroneController droneController = mock(DroneController.class);
        when(droneController.getLatestTelemetry(anyString())).thenReturn(null);
        MissionStateService missionStateService =
                mock(MissionStateService.class);
        when(missionStateService.getMissionForDrone("DRONE-001"))
                .thenReturn(Map.of(
                        "missionId", "mission-return",
                        "destination", "Zone E",
                        "status", "RETURNING_TO_BASE"));
        DroneSimulationService simulator = new DroneSimulationService(
                droneController,
                missionStateService,
                true,
                1000,
                8,
                0.02,
                4);
        Instant firstTick = Instant.parse("2026-01-01T00:00:00Z");

        simulator.tick(firstTick);

        verify(droneController, never()).signalSimulatedMissionArrival(
                anyString(), anyString(), anyString());
        // Drone moves towards home base over return flight duration
        simulator.tick(firstTick.plusSeconds(400));

        // Ticks through landing descent sequence (3 seconds)
        for (int i = 1; i <= 3; i++) {
            simulator.tick(firstTick.plusSeconds(400 + i));
        }

        verify(droneController).signalSimulatedMissionArrival(
                "DRONE-001", "mission-return", "RETURN_TO_BASE");
        ArgumentCaptor<Map<String, Object>> telemetry =
                ArgumentCaptor.forClass(Map.class);
        verify(droneController, org.mockito.Mockito.atLeastOnce())
                .ingestSimulatedTelemetry(telemetry.capture());
        Map<String, Object> arrival = telemetry.getAllValues().stream()
                .filter(m -> "DRONE-001".equals(m.get("droneId")))
                .reduce((prev, curr) -> curr)
                .orElseThrow();
        double[] homePosition = DroneCoordinates.initialPosition(1);
        assertEquals(homePosition[0], arrival.get("latitude"));
        assertEquals(homePosition[1], arrival.get("longitude"));
        assertTrue(((Number) arrival.get("missionProgressPercent")).doubleValue() >= 95.0);
    }

    @Test
    void simulatorCanBeStoppedAndRestarted() {
        DroneSimulationService simulator = new DroneSimulationService(
                mock(DroneController.class),
                mock(MissionStateService.class),
                false,
                1000,
                8,
                0.02,
                4);

        assertTrue((Boolean) simulator.start().get("enabled"));
        assertFalse((Boolean) simulator.stop().get("enabled"));
        assertTrue((Boolean) simulator.start().get("enabled"));
    }

    @Test
    void simulatorDoesNotReplaceHardwareOrUnspecifiedTelemetry() {
        for (String source : List.of("HARDWARE", "LEGACY_UNSPECIFIED")) {
            DroneController droneController = mock(DroneController.class);
            when(droneController.getLatestTelemetry(anyString()))
                    .thenReturn(null);
            when(droneController.getLatestTelemetry("DRONE-001"))
                    .thenReturn(Map.of("telemetrySource", source));
            DroneSimulationService simulator = new DroneSimulationService(
                    droneController,
                    mock(MissionStateService.class),
                    true,
                    1000,
                    8,
                    0.02,
                    4);

            simulator.tick();

            ArgumentCaptor<Map<String, Object>> telemetry =
                    ArgumentCaptor.forClass(Map.class);
            verify(droneController, org.mockito.Mockito.times(49))
                    .ingestSimulatedTelemetry(telemetry.capture());
            assertTrue(telemetry.getAllValues().stream()
                    .noneMatch(sample ->
                            "DRONE-001".equals(sample.get("droneId"))));
        }
    }
}
