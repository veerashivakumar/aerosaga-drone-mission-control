package com.aerosaga.dronemissioncontrol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class MissionStateServiceTests {

    @Test
    void filtersMissionsByCaseInsensitiveSearchAndStatus() {
        MissionRepository repository = mock(MissionRepository.class);
        WebSocketEventService webSocketEventService =
                mock(WebSocketEventService.class);
        when(repository.findAll()).thenReturn(List.of(
                new MissionEntity(
                        "mission-123", "DRONE-001", "North Depot", "COMPLETED"),
                new MissionEntity(
                        "mission-456", "DRONE-002", "South Depot", "PENDING")));

        MissionStateService service =
                new MissionStateService(repository, webSocketEventService);

        var result = service.getAllMissions(" NORTH ", "completed");

        assertEquals(1, result.size());
        assertEquals("mission-123", result.iterator().next().get("missionId"));
    }

    @Test
    void persistsWorkflowFailureCodeWithTerminalStatus() {
        MissionRepository repository = mock(MissionRepository.class);
        WebSocketEventService webSocketEventService =
                mock(WebSocketEventService.class);
        MissionEntity mission = new MissionEntity(
                "mission-failed", "DRONE-010", "Test Depot", "IN_PROGRESS");
        when(repository.findById("mission-failed"))
                .thenReturn(Optional.of(mission));
        when(repository.save(mission)).thenReturn(mission);

        MissionStateService service =
                new MissionStateService(repository, webSocketEventService);

        var result = service.markFailed(
                "mission-failed", "WORKFLOW_EXECUTION_FAILURE");

        assertEquals("FAILED", result.get("status"));
        assertEquals(
                "WORKFLOW_EXECUTION_FAILURE",
                result.get("failureCode"));
        assertEquals(
                "WORKFLOW_EXECUTION_FAILURE",
                mission.getFailureCode());
    }

    @Test
    void exposesPersistedRecoveryOutcome() {
        MissionRepository repository = mock(MissionRepository.class);
        WebSocketEventService webSocketEventService =
                mock(WebSocketEventService.class);
        MissionEntity mission = new MissionEntity(
                "mission-recovery", "DRONE-012", "Test Depot", "COMPLETED");
        when(repository.findById("mission-recovery"))
                .thenReturn(Optional.of(mission));
        when(repository.save(mission)).thenReturn(mission);

        MissionStateService service =
                new MissionStateService(repository, webSocketEventService);

        var result = service.markRecoveryOutcome(
                "mission-recovery",
                "SUCCEEDED",
                "Drone reconnected successfully");

        assertEquals("SUCCEEDED", result.get("recoveryOutcome"));
        assertEquals(
                "Drone reconnected successfully",
                result.get("recoveryDetails"));
    }
}
