package com.aerosaga.dronemissioncontrol;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PackageDeliveryMissionTests {

    @Test
    void missionStateServiceStoresPackageIdAndSteps() {
        MissionRepository repository = mock(MissionRepository.class);
        WebSocketEventService webSocketEventService = mock(WebSocketEventService.class);
        MissionStateService service = new MissionStateService(repository, webSocketEventService);

        when(repository.save(any(MissionEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, String> mission = service.createMission(
                "MSN-TEST-100", "DRONE-001", "Zone 4 Hub", "NORMAL", "PKG-9999", "wf-msn-100");

        assertEquals("MSN-TEST-100", mission.get("missionId"));
        assertEquals("DRONE-001", mission.get("droneId"));
        assertEquals("PKG-9999", mission.get("packageId"));
        assertEquals("wf-msn-100", mission.get("workflowId"));
        assertEquals("ASSIGNED", mission.get("currentStep"));

        // Setup entity in repo
        MissionEntity entity = new MissionEntity("MSN-TEST-100", "DRONE-001", "Zone 4 Hub", "PENDING");
        entity.setPackageId("PKG-9999");
        entity.setWorkflowId("wf-msn-100");
        when(repository.findById("MSN-TEST-100")).thenReturn(Optional.of(entity));

        // Step progression
        Map<String, String> step1 = service.updateStep("MSN-TEST-100", "PRE_FLIGHT");
        assertEquals("PRE_FLIGHT", step1.get("currentStep"));

        Map<String, String> step2 = service.updateStep("MSN-TEST-100", "TAKEOFF");
        assertEquals("TAKEOFF", step2.get("currentStep"));

        Map<String, String> step3 = service.updateStep("MSN-TEST-100", "EN_ROUTE");
        assertEquals("EN_ROUTE", step3.get("currentStep"));

        Map<String, String> step4 = service.updateStep("MSN-TEST-100", "ARRIVED");
        assertEquals("ARRIVED", step4.get("currentStep"));

        Map<String, String> step5 = service.updateStep("MSN-TEST-100", "PACKAGE_DELIVERY");
        assertEquals("PACKAGE_DELIVERY", step5.get("currentStep"));

        // Delivery confirmation
        Map<String, String> confirmed = service.confirmDelivery("MSN-TEST-100", "DELIVERED_SUCCESS");
        assertEquals("DELIVERED", confirmed.get("currentStep"));
        assertEquals("DELIVERED_SUCCESS", confirmed.get("deliveryResult"));
        assertNotNull(confirmed.get("deliveredAt"));
    }

    @Test
    void missionStatusActivityImplUpdatesSteps() {
        MissionStateService missionService = mock(MissionStateService.class);
        MissionStatusActivityImpl activity = new MissionStatusActivityImpl(missionService);

        activity.markPreFlight("MSN-001");
        verify(missionService).updateStep("MSN-001", "PRE_FLIGHT");

        activity.markTakeoff("MSN-001");
        verify(missionService).updateStep("MSN-001", "TAKEOFF");

        activity.markEnRoute("MSN-001");
        verify(missionService).updateStep("MSN-001", "EN_ROUTE");

        activity.markArrived("MSN-001");
        verify(missionService).updateStep("MSN-001", "ARRIVED");

        activity.performPackageDelivery("MSN-001");
        verify(missionService).updateStep("MSN-001", "PACKAGE_DELIVERY");

        activity.confirmDelivery("MSN-001");
        verify(missionService).confirmDelivery("MSN-001", "CONFIRMED");
    }

    @Test
    void missionControllerAutoAssignsDroneWhenRequested() {
        MissionStateService missionService = mock(MissionStateService.class);
        WorkflowClient workflowClient = mock(WorkflowClient.class);
        NormalDeliveryWorkflow workflow = mock(NormalDeliveryWorkflow.class);

        when(workflowClient.newWorkflowStub(
                eq(NormalDeliveryWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(workflow);

        when(missionService.findAvailableDrone()).thenReturn("DRONE-042");
        when(missionService.createMission(
                any(), eq("DRONE-042"), eq("Central Depot"), eq("NORMAL"), eq("PKG-555"), any()))
                .thenAnswer(inv -> {
                    Map<String, String> m = new HashMap<>();
                    m.put("missionId", inv.getArgument(0));
                    m.put("droneId", "DRONE-042");
                    m.put("destination", "Central Depot");
                    m.put("packageId", "PKG-555");
                    m.put("workflowId", inv.getArgument(5));
                    m.put("status", "PENDING");
                    m.put("currentStep", "ASSIGNED");
                    return m;
                });

        MissionController controller = new MissionController(missionService, workflowClient);

        Map<String, String> req = new HashMap<>();
        req.put("droneId", "AUTO");
        req.put("destination", "Central Depot");
        req.put("packageId", "PKG-555");
        req.put("testMode", "true");

        try (var mockedStatic = mockStatic(WorkflowClient.class)) {
            Map<String, String> result = controller.createMission(req);
            assertEquals("DRONE-042", result.get("droneId"));
            assertEquals("PKG-555", result.get("packageId"));
            assertEquals("Central Depot", result.get("destination"));
            assertEquals("ASSIGNED", result.get("currentStep"));
        }
    }
}
