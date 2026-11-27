package com.aerosaga.dronemissioncontrol;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MissionControllerTests {

    @Test
    void createsStormMissionInPausedStatus() {
        MissionStateService missionService = mock(MissionStateService.class);
        WorkflowClient workflowClient = mock(WorkflowClient.class);
        DroneMissionWorkflow workflow = mock(DroneMissionWorkflow.class);

        when(workflowClient.newWorkflowStub(
                eq(DroneMissionWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(workflow);

        when(missionService.createMission(
                any(), eq("DRONE-008"), eq("Storm Test Zone"), eq("STORM")))
                .thenAnswer(invocation -> {
                    Map<String, String> mission = new HashMap<>();
                    mission.put("missionId", invocation.getArgument(0));
                    mission.put("droneId", "DRONE-008");
                    mission.put("destination", "Storm Test Zone");
                    mission.put("status", "PENDING");
                    return mission;
                });

        when(missionService.updateStatus(any(), eq("PAUSED")))
                .thenAnswer(invocation -> {
                    Map<String, String> mission = new HashMap<>();
                    mission.put("missionId", invocation.getArgument(0));
                    mission.put("droneId", "DRONE-008");
                    mission.put("status", "PAUSED");
                    return mission;
                });

        MissionController controller =
                new MissionController(missionService, workflowClient);

        Map<String, String> request = Map.of(
                "droneId", "DRONE-008",
                "destination", "Storm Test Zone",
                "stormMode", "true",
                "testMode", "true");

        try (var mockedStatic = mockStatic(WorkflowClient.class)) {
            Map<String, String> result = controller.createMission(request);

            assertEquals("PAUSED", result.get("status"));
            assertEquals("DRONE-008", result.get("droneId"));
            assertEquals(
                    "Storm detected. Drone is offline; mission paused.",
                    result.get("message"));

            verify(workflowClient).newWorkflowStub(
                    eq(DroneMissionWorkflow.class), any(WorkflowOptions.class));
            verify(missionService).updateStatus(
                    result.get("missionId"), "PAUSED");
        }
    }

    @Test
    void createsNormalMissionWithoutStormMode() {
        MissionStateService missionService = mock(MissionStateService.class);
        WorkflowClient workflowClient = mock(WorkflowClient.class);
        NormalDeliveryWorkflow workflow = mock(NormalDeliveryWorkflow.class);

        when(workflowClient.newWorkflowStub(
                eq(NormalDeliveryWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(workflow);

        when(missionService.createMission(
                any(), eq("DRONE-009"), eq("Normal Test Zone"), eq("NORMAL")))
                .thenAnswer(invocation -> {
                    Map<String, String> mission = new HashMap<>();
                    mission.put("missionId", invocation.getArgument(0));
                    mission.put("droneId", "DRONE-009");
                    mission.put("destination", "Normal Test Zone");
                    mission.put("status", "PENDING");
                    return mission;
                });

        MissionController controller =
                new MissionController(missionService, workflowClient);

        Map<String, String> request = Map.of(
                "droneId", "DRONE-009",
                "destination", "Normal Test Zone");

        try (var mockedStatic = mockStatic(WorkflowClient.class)) {
            Map<String, String> result = controller.createMission(request);

            assertEquals("PENDING", result.get("status"));
            assertEquals("DRONE-009", result.get("droneId"));

            verify(workflowClient).newWorkflowStub(
                    eq(NormalDeliveryWorkflow.class), any(WorkflowOptions.class));
        }
    }

    @Test
    void sendsCancellationSignalToNormalMission() {
        MissionStateService missionService = mock(MissionStateService.class);
        WorkflowClient workflowClient = mock(WorkflowClient.class);
        NormalDeliveryWorkflow workflow = mock(NormalDeliveryWorkflow.class);
        Map<String, String> mission = new HashMap<>();
        mission.put("missionId", "mission-cancel-test");
        mission.put("droneId", "DRONE-010");
        mission.put("status", "IN_PROGRESS");

        when(missionService.getMission("mission-cancel-test"))
                .thenReturn(mission);
        when(workflowClient.newWorkflowStub(
                NormalDeliveryWorkflow.class, "normal-delivery-mission-cancel-test"))
                .thenReturn(workflow);

        MissionController controller =
                new MissionController(missionService, workflowClient);

        Map<String, String> result =
                controller.cancelMission("mission-cancel-test");

        assertEquals("Cancellation signal sent.", result.get("message"));
        verify(workflow).requestCancel();
    }

    @Test
    void sendsReturnToBaseSignalWithoutUsingAbortSemantics() {
        MissionStateService missionService = mock(MissionStateService.class);
        WorkflowClient workflowClient = mock(WorkflowClient.class);
        NormalDeliveryWorkflow workflow = mock(NormalDeliveryWorkflow.class);
        Map<String, String> mission = new HashMap<>();
        mission.put("missionId", "mission-return-test");
        mission.put("droneId", "DRONE-011");
        mission.put("status", "IN_PROGRESS");

        when(missionService.getMission("mission-return-test"))
                .thenReturn(mission);
        when(missionService.getWorkflowType("mission-return-test"))
                .thenReturn("NORMAL");
        when(workflowClient.newWorkflowStub(
                NormalDeliveryWorkflow.class,
                "normal-delivery-mission-return-test"))
                .thenReturn(workflow);

        MissionController controller =
                new MissionController(missionService, workflowClient);

        Map<String, String> result =
                controller.requestReturnToBase("mission-return-test");

        assertEquals("Return-to-base signal sent.", result.get("message"));
        verify(workflow).requestReturnToBase();
    }

    @Test
    void rejectsUnknownMissionStatusFilter() {
        MissionController controller = new MissionController(
                mock(MissionStateService.class),
                mock(WorkflowClient.class));

        assertThrows(ResponseStatusException.class,
                () -> controller.getAllMissions(null, "active"));
    }

    @Test
    void rejectsDestinationLongerThanThePersistedMissionField() {
        MissionController controller = new MissionController(
                mock(MissionStateService.class),
                mock(WorkflowClient.class));
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.createMission(Map.of(
                        "droneId", "DRONE-001",
                        "destination", "x".repeat(101))));

        assertEquals(
                org.springframework.http.HttpStatus.BAD_REQUEST,
                exception.getStatusCode());
    }
}

