package com.aerosaga.dronemissioncontrol;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MissionStateService {

    private final MissionRepository missionRepository;

    private final Map<String, String> latestMissionByDrone =
            new ConcurrentHashMap<>();

    private final WebSocketEventService webSocketEventService;
    private final AlertService alertService;

    public MissionStateService(
            MissionRepository missionRepository,
            WebSocketEventService webSocketEventService) {
        this(missionRepository, webSocketEventService, null);
    }

    @Autowired
    public MissionStateService(
            MissionRepository missionRepository,
            WebSocketEventService webSocketEventService,
            @Autowired(required = false) AlertService alertService) {
        this.missionRepository = missionRepository;
        this.webSocketEventService = webSocketEventService;
        this.alertService = alertService;
    }

    @Transactional
    public Map<String, String> createMission(
            String missionId, String droneId, String destination) {
        return createMission(missionId, droneId, destination, "NORMAL", null, null);
    }

    @Transactional
    public Map<String, String> createMission(
            String missionId,
            String droneId,
            String destination,
            String workflowType) {
        return createMission(missionId, droneId, destination, workflowType, null, null);
    }

    @Transactional
    public Map<String, String> createMission(
            String missionId,
            String droneId,
            String destination,
            String workflowType,
            String packageId,
            String workflowId) {

        MissionEntity entity = new MissionEntity(
                missionId, droneId, destination, "PENDING");
        entity.setWorkflowType(workflowType);
        entity.setCurrentStep("ASSIGNED");
        entity.setPackageId(packageId != null && !packageId.isBlank()
                ? packageId
                : "PKG-" + missionId.substring(0, Math.min(8, missionId.length())).toUpperCase(Locale.ROOT));
        entity.setWorkflowId(workflowId != null && !workflowId.isBlank()
                ? workflowId
                : ("STORM".equalsIgnoreCase(workflowType)
                        ? "drone-mission-" + missionId
                        : "normal-delivery-" + missionId));
        entity.setDeliveryResult("PENDING");

        missionRepository.save(entity);
        latestMissionByDrone.put(droneId, missionId);

        Map<String, String> mission = toMap(entity);

        webSocketEventService.publishMissionStatus(
                new LinkedHashMap<>(mission));

        if (alertService != null) {
            alertService.createAlert(
                    "MISSION_STARTED",
                    "info",
                    "Mission Started",
                    "Mission " + missionId + " assigned to " + droneId + " towards " + destination,
                    droneId,
                    missionId);
        }

        return mission;
    }

    @Transactional(readOnly = true)
    public Map<String, String> getMission(String missionId) {
        return missionRepository.findById(missionId)
                .map(this::toMap)
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public String getWorkflowType(String missionId) {
        return missionRepository.findById(missionId)
                .map(MissionEntity::getWorkflowType)
                .filter(type -> type != null && !type.isBlank())
                .orElse("NORMAL");
    }

    @Transactional(readOnly = true)
    public Collection<Map<String, String>> getAllMissions() {
        return getAllMissions(null, null);
    }

    @Transactional(readOnly = true)
    public Collection<Map<String, String>> getAllMissions(
            String search, String status) {
        String normalizedSearch = search == null
                ? ""
                : search.trim().toLowerCase(Locale.ROOT);

        return missionRepository.findAll().stream()
                .filter(mission -> {
                    if (normalizedSearch.isEmpty()) {
                        return true;
                    }
                    String mid = mission.getMissionId().toLowerCase(Locale.ROOT);
                    String did = mission.getDroneId().toLowerCase(Locale.ROOT);
                    String dest = mission.getDestination().toLowerCase(Locale.ROOT);
                    String pkg = mission.getPackageId() != null
                            ? mission.getPackageId().toLowerCase(Locale.ROOT)
                            : "";
                    String shortDid = did.replace("drone-00", "d-")
                            .replace("drone-0", "d-")
                            .replace("drone-", "d-");
                    return mid.contains(normalizedSearch)
                            || did.contains(normalizedSearch)
                            || shortDid.contains(normalizedSearch)
                            || dest.contains(normalizedSearch)
                            || pkg.contains(normalizedSearch);
                })
                .filter(mission -> status == null
                        || status.equalsIgnoreCase(mission.getStatus()))
                .sorted(Comparator.comparing(
                        MissionEntity::getCreatedAt,
                        Comparator.nullsLast(Comparator.naturalOrder())).reversed())
                .map(this::toMap)
                .collect(Collectors.toList());
    }

    @Transactional
    public Map<String, String> updateStatus(
            String missionId, String status) {

        MissionEntity entity = missionRepository.findById(missionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Mission not found: " + missionId));

        entity.setStatus(status);
        if (!"FAILED".equals(status)) {
            entity.setFailureCode(null);
        }
        if ("COMPLETED".equals(status)) {
            entity.setCurrentStep("COMPLETED");
        } else if ("RETURNING_TO_BASE".equals(status)) {
            entity.setCurrentStep("RETURN_TO_BASE");
        } else if ("PAUSED".equals(status)) {
            entity.setCurrentStep("RECOVERING");
        } else if ("CANCELLED".equals(status)) {
            entity.setCurrentStep("CANCELLED");
        } else if ("ABORTED".equals(status)) {
            entity.setCurrentStep("ABORTED");
        }
        entity = missionRepository.save(entity);

        Map<String, String> mission = toMap(entity);

        webSocketEventService.publishMissionStatus(
                new LinkedHashMap<>(mission));

        if (alertService != null) {
            switch (status) {
                case "RETURNING_TO_BASE" -> alertService.createAlert(
                        "RETURN_TO_BASE",
                        "info",
                        "Return-to-Base Initiated",
                        entity.getDroneId() + " returning to Home Base for mission " + missionId,
                        entity.getDroneId(),
                        missionId);
                case "COMPLETED" -> {
                    alertService.createAlert(
                            "DRONE_LANDED",
                            "success",
                            "Drone Landed at Home Base",
                            entity.getDroneId() + " safely landed and docked at Home Base depot",
                            entity.getDroneId(),
                            missionId);
                    alertService.createAlert(
                            "MISSION_COMPLETED",
                            "success",
                            "Mission Completed",
                            "Mission " + missionId + " completed successfully",
                            entity.getDroneId(),
                            missionId);
                }
                case "CANCELLED" -> alertService.createAlert(
                        "MISSION_CANCELLED",
                        "warning",
                        "Mission Cancelled",
                        "Mission " + missionId + " was cancelled by operator",
                        entity.getDroneId(),
                        missionId);
                case "ABORTED" -> alertService.createAlert(
                        "EMERGENCY_ABORT",
                        "danger",
                        "Emergency Abort Initiated",
                        "Emergency abort triggered for mission " + missionId,
                        entity.getDroneId(),
                        missionId);
                default -> {
                }
            }
        }

        return mission;
    }

    @Transactional
    public Map<String, String> updateStep(
            String missionId, String step) {
        MissionEntity entity = missionRepository.findById(missionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Mission not found: " + missionId));

        entity.setCurrentStep(step);
        entity = missionRepository.save(entity);

        Map<String, String> mission = toMap(entity);
        webSocketEventService.publishMissionStatus(
                new LinkedHashMap<>(mission));

        if (alertService != null) {
            if ("TAKEOFF".equalsIgnoreCase(step)) {
                alertService.createAlert(
                        "DRONE_TAKEOFF",
                        "info",
                        "Drone Takeoff",
                        entity.getDroneId() + " takeoff initiated for mission " + missionId,
                        entity.getDroneId(),
                        missionId);
            } else if ("EN_ROUTE".equalsIgnoreCase(step)) {
                alertService.createAlert(
                        "OUTBOUND_FLIGHT",
                        "info",
                        "Outbound Flight En Route",
                        entity.getDroneId() + " cruising en route to " + entity.getDestination(),
                        entity.getDroneId(),
                        missionId);
            } else if ("ARRIVED".equalsIgnoreCase(step)) {
                alertService.createAlert(
                        "DRONE_ARRIVED",
                        "info",
                        "Drone Arrived at Destination",
                        entity.getDroneId() + " arrived at destination " + entity.getDestination(),
                        entity.getDroneId(),
                        missionId);
            }
        }

        return mission;
    }

    @Transactional
    public Map<String, String> confirmDelivery(
            String missionId, String deliveryResult) {
        MissionEntity entity = missionRepository.findById(missionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Mission not found: " + missionId));

        entity.setDeliveryResult(deliveryResult);
        entity.setDeliveredAt(java.time.Instant.now());
        entity.setCurrentStep("DELIVERED");
        entity = missionRepository.save(entity);

        Map<String, String> mission = toMap(entity);
        webSocketEventService.publishMissionStatus(
                new LinkedHashMap<>(mission));

        if (alertService != null) {
            alertService.createAlert(
                    "PACKAGE_DELIVERED",
                    "success",
                    "Package Delivery Confirmed",
                    "Package successfully delivered at " + entity.getDestination() + " for mission " + missionId,
                    entity.getDroneId(),
                    missionId);
        }

        return mission;
    }

    @Transactional(readOnly = true)
    public String findAvailableDrone() {
        for (int i = 1; i <= 50; i++) {
            String droneId = String.format("DRONE-%03d", i);
            if (DroneSimulationService.OFFLINE_DRONES.contains(droneId)
                    || DroneSimulationService.LOW_BATTERY_DRONES.contains(droneId)) {
                continue;
            }
            if (!hasActiveMission(droneId)) {
                return droneId;
            }
        }
        return null;
    }

    @Transactional
    public Map<String, String> markFailed(
            String missionId, String failureCode) {
        MissionEntity entity = missionRepository.findById(missionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Mission not found: " + missionId));

        entity.setStatus("FAILED");
        entity.setFailureCode(failureCode);
        entity = missionRepository.save(entity);

        Map<String, String> mission = toMap(entity);
        webSocketEventService.publishMissionStatus(
                new LinkedHashMap<>(mission));

        if (alertService != null) {
            alertService.createAlert(
                    "MISSION_FAILED",
                    "danger",
                    "Mission Failed",
                    "Mission " + missionId + " failed with code: " + failureCode,
                    entity.getDroneId(),
                    missionId);
        }

        return mission;
    }

    @Transactional
    public Map<String, String> markRecoveryOutcome(
            String missionId, String outcome, String details) {
        MissionEntity entity = missionRepository.findById(missionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Mission not found: " + missionId));

        entity.setRecoveryOutcome(outcome);
        entity.setRecoveryDetails(details);
        entity = missionRepository.save(entity);

        Map<String, String> mission = toMap(entity);
        webSocketEventService.publishMissionStatus(
                new LinkedHashMap<>(mission));
        return mission;
    }

    @Transactional(readOnly = true)
    public boolean hasActiveMission(String droneId) {
        return missionRepository.existsByDroneIdAndStatusIn(
                droneId,
                List.of(
                        "PENDING",
                        "IN_PROGRESS",
                        "PAUSED",
                        "RETURNING_TO_BASE"));
    }

    @Transactional(readOnly = true)
    public Map<String, String> getMissionForDrone(String droneId) {
        return missionRepository.findByDroneId(droneId).stream()
                .max(Comparator.comparing(
                        MissionEntity::getCreatedAt,
                        Comparator.nullsFirst(Comparator.naturalOrder())))
                .map(this::toMap)
                .orElse(null);
    }

    private Map<String, String> toMap(MissionEntity entity) {
        Map<String, String> mission = new LinkedHashMap<>();

        mission.put("missionId", entity.getMissionId());
        String workflowId = entity.getWorkflowId() != null
                ? entity.getWorkflowId()
                : ("STORM".equalsIgnoreCase(entity.getWorkflowType())
                        ? "drone-mission-" + entity.getMissionId()
                        : "normal-delivery-" + entity.getMissionId());
        mission.put("workflowId", workflowId);
        mission.put("droneId", entity.getDroneId());
        mission.put("destination", entity.getDestination());
        mission.put("status", entity.getStatus());
        String currentStep = entity.getCurrentStep() != null
                ? entity.getCurrentStep()
                : entity.getStatus();
        mission.put("currentStep", currentStep);
        if (entity.getPackageId() != null) {
            mission.put("packageId", entity.getPackageId());
        }
        mission.put("deliveryResult", entity.getDeliveryResult() != null
                ? entity.getDeliveryResult()
                : "PENDING");
        if (entity.getDeliveredAt() != null) {
            mission.put("deliveredAt", entity.getDeliveredAt().toString());
        }
        mission.put("createdAt", entity.getCreatedAt() == null
                ? null : entity.getCreatedAt().toString());
        if (entity.getFailureCode() != null) {
            mission.put("failureCode", entity.getFailureCode());
        }
        mission.put("recoveryOutcome",
                entity.getRecoveryOutcome() == null
                        ? "NONE" : entity.getRecoveryOutcome());
        if (entity.getRecoveryDetails() != null) {
            mission.put("recoveryDetails", entity.getRecoveryDetails());
        }

        return mission;
    }
}
