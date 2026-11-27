
package com.aerosaga.dronemissioncontrol;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowOptions;

@RestController
@RequestMapping("/api/missions")
public class MissionController {

    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(MissionController.class);

    private static final int MAX_DESTINATION_LENGTH = 100;
    private static final long DEFAULT_STORM_WAIT_SECONDS = 2 * 60 * 60;
    private static final long TEST_STORM_WAIT_SECONDS = 10;

    private static final Set<String> VALID_STATUSES = Set.of(
            "PENDING",
            "IN_PROGRESS",
            "PAUSED",
            "RETURNING_TO_BASE",
            "COMPLETED",
            "FAILED",
            "ABORTED",
            "CANCELLED");

    private final MissionStateService missionStateService;
    private final WorkflowClient workflowClient;

    @org.springframework.beans.factory.annotation.Value("${aerosaga.temporal.task-queue:DRONE_MISSION_QUEUE}")
    private String taskQueue = TemporalWorkerConfig.TASK_QUEUE;

    public MissionController(
            MissionStateService missionStateService,
            WorkflowClient workflowClient) {
        this.missionStateService = missionStateService;
        this.workflowClient = workflowClient;
    }

    @PostMapping
    public Map<String, String> createMission(
            @RequestBody Map<String, String> request) {

        String droneId = request.get("droneId");
        String destination = request.get("destination");
        String packageId = request.get("packageId");

        if (destination == null || destination.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "destination is required");
        }
        if (destination.length() > MAX_DESTINATION_LENGTH) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "destination must be 100 characters or fewer");
        }

        if (droneId == null || droneId.isBlank()
                || "auto".equalsIgnoreCase(droneId)
                || "AUTO".equalsIgnoreCase(droneId)) {
            droneId = missionStateService.findAvailableDrone();
            if (droneId == null) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "No available idle drone for assignment.");
            }
        }

        if (!droneId.matches("DRONE-\\d{3}")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid droneId format");
        }

        int droneNumber = Integer.parseInt(droneId.substring(6));

        if (droneNumber < 1 || droneNumber > 50) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unknown droneId: " + droneId);
        }

        if (missionStateService.hasActiveMission(droneId)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This drone already has an active mission.");
        }

        String missionId = UUID.randomUUID().toString();

        boolean stormMode =
                Boolean.parseBoolean(request.get("stormMode"));

        boolean testMode =
                Boolean.parseBoolean(request.get("testMode"));

        long waitSeconds = testMode
                ? TEST_STORM_WAIT_SECONDS
                : DEFAULT_STORM_WAIT_SECONDS;

        String workflowId = stormMode
                ? "drone-mission-" + missionId
                : "normal-delivery-" + missionId;

        Map<String, String> mission = (packageId != null && !packageId.isBlank())
                ? missionStateService.createMission(
                        missionId, droneId, destination,
                        stormMode ? "STORM" : "NORMAL",
                        packageId, workflowId)
                : missionStateService.createMission(
                        missionId, droneId, destination,
                        stormMode ? "STORM" : "NORMAL");

        if (mission != null) {
            mission.putIfAbsent("workflowId", workflowId);
            mission.putIfAbsent("currentStep", "ASSIGNED");
        }

        try {
            if (stormMode) {
                DroneMissionWorkflow workflow =
                        workflowClient.newWorkflowStub(
                                DroneMissionWorkflow.class,
                                WorkflowOptions.newBuilder()
                                        .setTaskQueue(taskQueue)
                                        .setWorkflowId(workflowId)
                                        .build());

                WorkflowClient.start(
                        workflow::handleDroneOffline,
                        missionId, droneId, waitSeconds);

                mission = missionStateService.updateStatus(
                        missionId, "PAUSED");

                mission.put(
                        "message",
                        "Storm detected. Drone is offline; mission paused.");

                return mission;
            }

            NormalDeliveryWorkflow workflow =
                    workflowClient.newWorkflowStub(
                            NormalDeliveryWorkflow.class,
                            WorkflowOptions.newBuilder()
                                    .setTaskQueue(taskQueue)
                                    .setWorkflowId(workflowId)
                                    .build());

            WorkflowClient.start(
                    workflow::deliverMission, missionId);

            return mission;

        } catch (WorkflowExecutionAlreadyStarted e) {
            missionStateService.markFailed(
                    missionId, "WORKFLOW_START_CONFLICT");
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A workflow has already been started for this mission.");
        } catch (RuntimeException e) {
            missionStateService.markFailed(
                    missionId, "WORKFLOW_START_FAILURE");
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Mission workflow could not be started.", e);
        }
    }

    @PostMapping("/fleet")
    public Map<String, Object> createFleet(
            @RequestBody Map<String, Object> request) {

        Object rawMissions = request.get("missions");

        if (!(rawMissions instanceof List<?> missionRequests)
                || missionRequests.size() < 2
                || missionRequests.size() > 50) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Provide between 2 and 50 missions.");
        }

        Set<String> droneIds = new HashSet<>();

        for (Object item : missionRequests) {
            if (!(item instanceof Map<?, ?> mission)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Each mission must be an object.");
            }

            Object rawDroneId = mission.get("droneId");
            Object rawDestination = mission.get("destination");

            if (!(rawDroneId instanceof String droneId)
                    || droneId.isBlank()
                    || !(rawDestination instanceof String destination)
                    || destination.isBlank()) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Each mission requires droneId and destination.");
            }
            if (destination.length() > MAX_DESTINATION_LENGTH) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "destination must be 100 characters or fewer");
            }

            if (!droneId.matches("DRONE-\\d{3}")) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid droneId: " + droneId);
            }

            int droneNumber = Integer.parseInt(droneId.substring(6));

            if (droneNumber < 1 || droneNumber > 50
                    || !droneIds.add(droneId)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Unknown or duplicate droneId: " + droneId);
            }

            if (missionStateService.hasActiveMission(droneId)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Drone already has an active mission: " + droneId);
            }
        }

        List<String> missionIds = new ArrayList<>();
        List<Map<String, String>> createdMissions = new ArrayList<>();

        for (Object item : missionRequests) {
            Map<?, ?> mission = (Map<?, ?>) item;
            String droneId = (String) mission.get("droneId");
            String destination = (String) mission.get("destination");
            String missionId = UUID.randomUUID().toString();

            createdMissions.add(
                    missionStateService.createMission(
                            missionId, droneId, destination));
            missionIds.add(missionId);
        }

        String fleetId = UUID.randomUUID().toString();

        FleetMissionWorkflow fleetWorkflow =
                workflowClient.newWorkflowStub(
                        FleetMissionWorkflow.class,
                        WorkflowOptions.newBuilder()
                                .setWorkflowId("fleet-mission-" + fleetId)
                                .setTaskQueue(taskQueue)
                                .build());

        try {
            WorkflowClient.start(fleetWorkflow::executeFleet, missionIds);
        } catch (RuntimeException e) {
            missionIds.forEach(missionId -> missionStateService.markFailed(
                    missionId, "WORKFLOW_START_FAILURE"));
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Fleet mission workflow could not be started.", e);
        }

        return Map.of(
                "fleetId", fleetId,
                "fleetState", "STARTED",
                "missionCount", createdMissions.size(),
                "missions", createdMissions);
    }
    @GetMapping
    public Collection<Map<String, String>> getAllMissions(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status) {
        String normalizedStatus = status == null || status.isBlank()
                ? null
                : status.trim().toUpperCase(Locale.ROOT);

        if (normalizedStatus != null
                && !VALID_STATUSES.contains(normalizedStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid mission status filter");
        }

        return missionStateService.getAllMissions(search, normalizedStatus);
    }

    @GetMapping("/{missionId}")
    public Map<String, String> getMission(
            @PathVariable String missionId) {

        Map<String, String> mission =
                missionStateService.getMission(missionId);

        if (mission == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Mission not found: " + missionId);
        }

        return mission;
    }

    @PutMapping("/{missionId}/status")
    public Map<String, String> updateMissionStatus(
            @PathVariable String missionId,
            @RequestBody Map<String, String> request) {

        Map<String, String> mission =
                missionStateService.getMission(missionId);

        if (mission == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Mission not found: " + missionId);
        }

        String status = request.get("status");

        if (status == null || !VALID_STATUSES.contains(status)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid mission status");
        }

        return missionStateService.updateStatus(missionId, status);
    }

    @PutMapping("/{missionId}/storm")
    public Map<String, String> simulateStorm(
            @PathVariable String missionId,
            @RequestParam(defaultValue = "false") boolean testMode) {

        Map<String, String> mission =
                missionStateService.getMission(missionId);

        if (mission == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Mission not found: " + missionId);
        }

        String currentStatus = mission.get("status");

        if ("COMPLETED".equals(currentStatus)
                || "FAILED".equals(currentStatus)
                || "PAUSED".equals(currentStatus)
                || "RETURNING_TO_BASE".equals(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot simulate a storm for a mission with status: "
                            + currentStatus);
        }

        long waitSeconds = testMode
                ? TEST_STORM_WAIT_SECONDS
                : DEFAULT_STORM_WAIT_SECONDS;

        try {
            if (!"NORMAL".equals(
                    missionStateService.getWorkflowType(missionId))) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Storm recovery is already active for this mission.");
            }

            NormalDeliveryWorkflow workflow =
                    workflowClient.newWorkflowStub(
                            NormalDeliveryWorkflow.class,
                            "normal-delivery-" + missionId);
            workflow.requestOffline(waitSeconds);
        } catch (WorkflowNotFoundException e) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Mission workflow is no longer active.", e);
        }

        missionStateService.updateStatus(missionId, "PAUSED");

        mission.put("status", "PAUSED");
        mission.put(
                "message",
                "Storm detected. Drone is offline; mission paused.");

        return mission;
    }

    @PutMapping("/{missionId}/abort")
    public Map<String, String> abortMission(
            @PathVariable String missionId) {

        Map<String, String> mission =
                missionStateService.getMission(missionId);

        if (mission == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Mission not found: " + missionId);
        }

        String status = mission.get("status");

        if ("ABORTED".equals(status)) {
            mission.put("message", "Mission is already aborted.");
            return mission;
        }

        if (!Set.of("PENDING", "IN_PROGRESS", "PAUSED", "RETURNING_TO_BASE").contains(status)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot abort a mission with status: " + status);
        }

        boolean signaled = false;
        try {
            if ("STORM".equals(
                    missionStateService.getWorkflowType(missionId))) {
                DroneMissionWorkflow workflow =
                        workflowClient.newWorkflowStub(
                                DroneMissionWorkflow.class,
                                "drone-mission-" + missionId);

                workflow.requestAbort();
                signaled = true;
            } else {
                NormalDeliveryWorkflow workflow =
                        workflowClient.newWorkflowStub(
                                NormalDeliveryWorkflow.class,
                                "normal-delivery-" + missionId);

                workflow.requestAbort();
                signaled = true;
            }
        } catch (WorkflowNotFoundException e) {
            logger.warn(
                    "Workflow not found when aborting mission {}; applying abort state directly",
                    missionId);
        } catch (RuntimeException e) {
            logger.warn(
                    "Could not signal abort to workflow for mission {}: {}",
                    missionId, e.getMessage());
        }

        mission = missionStateService.updateStatus(missionId, "ABORTED");
        mission.put("message", signaled ? "Emergency abort signal sent." : "Emergency abort applied directly.");
        return mission;
    }

    @PutMapping("/{missionId}/return-to-base")
    public Map<String, String> requestReturnToBase(
            @PathVariable String missionId) {

        Map<String, String> mission =
                missionStateService.getMission(missionId);

        if (mission == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Mission not found: " + missionId);
        }

        String status = mission.get("status");

        if ("RETURNING_TO_BASE".equals(status)) {
            mission.put("message", "Drone is already returning to base.");
            return mission;
        }

        if (!Set.of("PENDING", "IN_PROGRESS", "PAUSED")
                .contains(status)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot request return to base for mission with status: "
                            + status);
        }

        boolean signaled = false;
        try {
            if ("STORM".equals(
                    missionStateService.getWorkflowType(missionId))) {
                DroneMissionWorkflow workflow =
                        workflowClient.newWorkflowStub(
                                DroneMissionWorkflow.class,
                                "drone-mission-" + missionId);
                workflow.requestReturnToBase();
                signaled = true;
            } else {
                NormalDeliveryWorkflow workflow =
                        workflowClient.newWorkflowStub(
                                NormalDeliveryWorkflow.class,
                                "normal-delivery-" + missionId);
                workflow.requestReturnToBase();
                signaled = true;
            }
        } catch (WorkflowNotFoundException e) {
            logger.warn(
                    "Workflow not found when requesting return to base for mission {}; applying state directly",
                    missionId);
        } catch (RuntimeException e) {
            logger.warn(
                    "Could not signal return to base to workflow for mission {}: {}",
                    missionId, e.getMessage());
        }

        mission = missionStateService.updateStatus(missionId, "RETURNING_TO_BASE");
        mission.put("message",
                signaled ? "Return-to-base signal sent." : "Return-to-base initiated for drone.");
        return mission;
    }

    @PutMapping("/{missionId}/cancel")
    public Map<String, String> cancelMission(
            @PathVariable String missionId) {

        Map<String, String> mission =
                missionStateService.getMission(missionId);

        if (mission == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Mission not found: " + missionId);
        }

        String status = mission.get("status");

        if ("CANCELLED".equals(status)) {
            mission.put("message", "Mission is already cancelled.");
            return mission;
        }

        if (!Set.of("PENDING", "IN_PROGRESS", "PAUSED", "RETURNING_TO_BASE").contains(status)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot cancel a mission with status: " + status);
        }

        boolean signaled = false;
        try {
            if ("STORM".equals(
                    missionStateService.getWorkflowType(missionId))) {
                DroneMissionWorkflow workflow =
                        workflowClient.newWorkflowStub(
                                DroneMissionWorkflow.class,
                                "drone-mission-" + missionId);

                workflow.requestCancel();
                signaled = true;
            } else {
                NormalDeliveryWorkflow workflow =
                        workflowClient.newWorkflowStub(
                                NormalDeliveryWorkflow.class,
                                "normal-delivery-" + missionId);

                workflow.requestCancel();
                signaled = true;
            }
        } catch (WorkflowNotFoundException e) {
            logger.warn(
                    "Workflow not found when cancelling mission {}; applying cancellation state directly",
                    missionId);
        } catch (RuntimeException e) {
            logger.warn(
                    "Could not signal cancel to workflow for mission {}: {}",
                    missionId, e.getMessage());
        }

        mission = missionStateService.updateStatus(missionId, "CANCELLED");
        mission.put("message", signaled ? "Cancellation signal sent." : "Cancellation applied directly.");
        return mission;
    }

    @GetMapping("/{missionId}/workflow-state")
    public Map<String, String> getWorkflowState(
            @PathVariable String missionId) {

        Map<String, String> mission =
                missionStateService.getMission(missionId);

        if (mission == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Mission not found: " + missionId);
        }

        String status = mission.get("status");
        String workflowState = status;

        if (Set.of("RETURNING_TO_BASE", "COMPLETED", "FAILED", "ABORTED", "CANCELLED")
                .contains(status)) {
            workflowState = status;
        } else {
            try {
                if ("STORM".equals(
                        missionStateService.getWorkflowType(missionId))) {
                    DroneMissionWorkflow workflow =
                            workflowClient.newWorkflowStub(
                                    DroneMissionWorkflow.class,
                                    "drone-mission-" + missionId);

                    workflowState = workflow.getWorkflowState();
                } else if (Set.of("PENDING", "IN_PROGRESS", "PAUSED")
                        .contains(status)) {
                    NormalDeliveryWorkflow workflow =
                            workflowClient.newWorkflowStub(
                                    NormalDeliveryWorkflow.class,
                                    "normal-delivery-" + missionId);

                    workflowState = workflow.getWorkflowState();
                }
            } catch (RuntimeException e) {
                workflowState = mission.get("currentStep") != null
                        ? mission.get("currentStep") : status;
            }
        }

        return Map.of(
                "missionId", missionId,
                "workflowState", workflowState != null ? workflowState : "UNKNOWN");
    }}
