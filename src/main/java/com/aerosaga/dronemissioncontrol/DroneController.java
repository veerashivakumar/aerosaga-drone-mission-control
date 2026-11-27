
package com.aerosaga.dronemissioncontrol;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowNotFoundException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class DroneController {

    private static final Logger logger =
            LoggerFactory.getLogger(DroneController.class);

    @Value("${aerosaga.telemetry.offline-threshold-seconds:30}")
    private long offlineThresholdSeconds = 30;

    @Value("${aerosaga.battery.low-threshold-percent:20}")
    private double lowBatteryThresholdPercent = 20;

    @Value("${aerosaga.telemetry.reconnection-timeout-seconds:30}")
    private long reconnectionTimeoutSeconds = 30;

    private final MissionStateService missionStateService;
    private final WebSocketEventService webSocketEventService;
    private final TelemetryRepository telemetryRepository;
    private final WorkflowClient workflowClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AlertService alertService;

    private final Map<String, Map<String, Object>> latestTelemetry =
            new ConcurrentHashMap<>();
    public DroneController(
            MissionStateService missionStateService,
            WebSocketEventService webSocketEventService,
            TelemetryRepository telemetryRepository,
            WorkflowClient workflowClient) {

        this.missionStateService = missionStateService;
        this.webSocketEventService = webSocketEventService;
        this.telemetryRepository = telemetryRepository;
        this.workflowClient = workflowClient;

        for (TelemetryEntity saved : telemetryRepository.findAll()) {
            Map<String, Object> telemetry = new LinkedHashMap<>();

            telemetry.put("droneId", saved.getDroneId());
            telemetry.put("latitude", saved.getLatitude());
            telemetry.put("longitude", saved.getLongitude());
            telemetry.put("altitude", saved.getAltitude());
            telemetry.put("batteryPercent", saved.getBatteryPercent());
            telemetry.put("timestamp", saved.getTimestamp());
            telemetry.put("telemetrySource",
                    saved.getTelemetrySource() == null
                            ? "LEGACY_UNSPECIFIED"
                            : saved.getTelemetrySource());
            telemetry.put("connectionStatus",
                    saved.getConnectionStatus() == null
                            ? "CONNECTED"
                            : saved.getConnectionStatus());
            if (saved.getSpeedMetersPerSecond() != null) {
                telemetry.put(
                        "speedMetersPerSecond",
                        saved.getSpeedMetersPerSecond());
            }
            if (saved.getHeadingDegrees() != null) {
                telemetry.put("headingDegrees", saved.getHeadingDegrees());
            }
            if (saved.getMissionProgressPercent() != null) {
                telemetry.put(
                        "missionProgressPercent",
                        saved.getMissionProgressPercent());
            }
            if (saved.getMissionId() != null) {
                telemetry.put("missionId", saved.getMissionId());
            }
            if (saved.getCurrentWaypoint() != null) {
                telemetry.put("currentWaypoint", saved.getCurrentWaypoint());
            }
            if (saved.getFlightState() != null) {
                telemetry.put("flightState", saved.getFlightState());
            }

            latestTelemetry.put(saved.getDroneId(), telemetry);
        }
    }

    @GetMapping("/api/drones")
    public List<Map<String, Object>> getDrones() {

        List<Map<String, Object>> drones = new ArrayList<>();
        for (int i = 1; i <= 50; i++) {

            String id = String.format("DRONE-%03d", i);

            Map<String, String> mission =
                    missionStateService.getMissionForDrone(id);

            String status = "IDLE";
            String missionStatus = "IDLE";

            if (mission != null && !mission.isEmpty()) {
                missionStatus = mission.get("status");

                if (missionStatus == null) {
                    missionStatus = "UNKNOWN";
                }

                switch (missionStatus) {
                    case "PAUSED" -> status = "PAUSED";
                    case "IN_PROGRESS" -> status = "IN_PROGRESS";
                    case "RETURNING_TO_BASE" ->
                            status = "RETURNING_TO_BASE";
                    case "COMPLETED" -> status = "IDLE";
                    case "FAILED" -> status = "FAILED";
                    case "ABORTED" -> status = "ABORTED";
                    case "CANCELLED" -> status = "CANCELLED";
                    case "PENDING" -> status = "PENDING";
                    default -> status = missionStatus;
                }
            }
            Map<String, Object> drone = new LinkedHashMap<>();

            drone.put("id", id);
            drone.put("droneId", id);
            drone.put("status", status);
            drone.put("missionStatus", missionStatus);
            drone.put("connectionStatus", "NEVER_CONNECTED");
            drone.put("telemetrySource", "NONE");
            double[] initialPosition = DroneCoordinates.initialPosition(i);
            drone.put("latitude", initialPosition[0]);
            drone.put("longitude", initialPosition[1]);
            drone.put("altitude", 0.0);
            drone.put("batteryPercent", null);
            drone.put("battery", null);
            drone.put("speedMetersPerSecond", 0.0);
            drone.put("headingDegrees", 0.0);
            drone.put("lowBattery", false);

            Map<String, Object> telemetry = latestTelemetry.get(id);

            if (telemetry != null) {
                // Use the latest received GPS and battery information.
                drone.putAll(telemetry);

                // Keep the API's drone identifiers and battery fields consistent.
                drone.put("id", id);
                drone.put("droneId", id);
                drone.put("battery", telemetry.get("batteryPercent"));
                Object batteryValue = telemetry.get("batteryPercent");
                boolean lowBattery = batteryValue instanceof Number battery
                        && battery.doubleValue()
                                <= lowBatteryThresholdPercent;
                drone.put("lowBattery", lowBattery);
                drone.put("missionStatus", missionStatus);

                boolean stale = isTelemetryStale(telemetry);
                String conn = String.valueOf(telemetry.getOrDefault(
                        "connectionStatus", "CONNECTED"));
                if (stale || "OFFLINE".equalsIgnoreCase(conn)) {
                    drone.put("connectionStatus", "OFFLINE");
                    drone.put("status", "OFFLINE");
                    drone.put("flightState", "OFFLINE");
                } else {
                    drone.put("connectionStatus", conn);
                }

                if (DroneSimulationService.LOW_BATTERY_DRONES.contains(id)) {
                    drone.put("lowBattery", true);
                    if (!"OFFLINE".equals(drone.get("connectionStatus"))) {
                        drone.put("flightState", "LOW_BATTERY");
                        drone.put("status", "Low Battery");
                    }
                }

                if (DroneSimulationService.OFFLINE_DRONES.contains(id)) {
                    drone.put("connectionStatus", "OFFLINE");
                    drone.put("status", "OFFLINE");
                    drone.put("flightState", "OFFLINE");
                    drone.put("speedMetersPerSecond", 0.0);
                    drone.put("altitude", 0.0);
                }
            }

            if (mission != null && !mission.isEmpty()) {
                drone.put("currentMission", mission.get("missionId"));
                drone.put("destination", mission.get("destination"));
                if (mission.get("currentStep") != null) {
                    drone.put("currentStep", mission.get("currentStep"));
                }
                if (mission.get("packageId") != null) {
                    drone.put("packageId", mission.get("packageId"));
                }
                if (mission.get("deliveryResult") != null) {
                    drone.put("deliveryResult", mission.get("deliveryResult"));
                }
                String activeStatus = missionStatus;
                if ("IN_PROGRESS".equals(activeStatus)
                        || "PAUSED".equals(activeStatus)) {
                    String missionId = mission.get("missionId");
                    String destination = mission.get("destination");
                    double[] target = DroneCoordinates.missionDestination(
                            id, missionId, destination);
                    drone.put("waypoints", List.of(Map.of(
                            "name", "DELIVERY_DESTINATION",
                            "latitude", target[0],
                            "longitude", target[1],
                            "altitude", 20.0)));
                } else if ("RETURNING_TO_BASE".equals(activeStatus)) {
                    int droneNumber = Integer.parseInt(id.substring(6));
                    double[] homePosition = DroneCoordinates.initialPosition(droneNumber);
                    drone.put("waypoints", List.of(Map.of(
                            "name", "HOME_BASE",
                            "latitude", homePosition[0],
                            "longitude", homePosition[1],
                            "altitude", 0.0)));
                }
            }
            if (!DroneSimulationService.OFFLINE_DRONES.contains(id)
                    && !DroneSimulationService.LOW_BATTERY_DRONES.contains(id)) {
                drone.put(
                        "flightState",
                        "OFFLINE".equals(drone.get("connectionStatus"))
                                ? "OFFLINE"
                                : telemetry == null
                                        || telemetry.get("flightState") == null
                                                ? deriveFlightState(
                                                        missionStatus,
                                                        drone.get("batteryPercent"))
                                                : telemetry.get("flightState"));
            }

            drones.add(drone);
        }

        return drones;
    }

    @GetMapping("/api/drones/{droneId}")
    public Map<String, Object> getDrone(
            @PathVariable String droneId) {

        return getDrones().stream()
                .filter(drone -> droneId.equals(drone.get("id")))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Drone not found: " + droneId));
    }

    @PostMapping("/api/drones/{droneId}/offline")
    public Map<String, Object> simulateOffline(
            @PathVariable String droneId) {
        if (!droneIdExists(droneId)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "Drone not found: " + droneId);
        }
        markSimulatedOffline(droneId);
        signalDroneOffline(droneId);
        return getDrone(droneId);
    }

    @PostMapping("/api/drones/{droneId}/reconnect")
    public Map<String, Object> simulateReconnect(
            @PathVariable String droneId) {
        if (!droneIdExists(droneId)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "Drone not found: " + droneId);
        }
        Map<String, Object> current = latestTelemetry.get(droneId);
        if (current == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "The drone has no telemetry to reconnect.");
        }
        Map<String, Object> reconnected = new LinkedHashMap<>(current);
        reconnected.put("timestamp", Instant.now().toString());
        reconnected.put("connectionStatus", "CONNECTED");
        reconnected.put("telemetrySource",
                reconnected.getOrDefault("telemetrySource", "SIMULATED"));
        ingestSimulatedTelemetry(reconnected);
        signalDroneReconnected(droneId);
        return getDrone(droneId);
    }

    @PostMapping("/api/telemetry")
    public Map<String, Object> receiveTelemetry(
            @RequestBody Map<String, Object> data) {

        Object droneIdValue = data.get("droneId");

        if (!(droneIdValue instanceof String droneId)
                || !droneId.matches("DRONE-\\d{3}")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A valid droneId such as DRONE-001 is required");
        }

        if (!droneIdExists(droneId)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Drone not found: " + droneId);
        }

        double latitude = readNumber(data, "latitude");
        double longitude = readNumber(data, "longitude");
        double altitude = readNumber(data, "altitude");
        double batteryPercent = readNumber(data, "batteryPercent");

        if (latitude < -90 || latitude > 90
                || longitude < -180 || longitude > 180
                || altitude < 0
                || batteryPercent < 0 || batteryPercent > 100) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Telemetry values are outside their valid ranges");
        }

        Instant telemetryTime = Instant.now();
        Object timestampValue = data.get("timestamp");

        if (timestampValue != null) {
            try {
                telemetryTime = Instant.parse(timestampValue.toString());
            } catch (DateTimeParseException ex) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Timestamp must be a valid ISO-8601 instant");
            }

            if (telemetryTime.isAfter(Instant.now().plusSeconds(30))) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Telemetry timestamp cannot be more than 30 seconds in the future");
            }
        }

        Double speedMetersPerSecond =
                readOptionalNumber(data, "speedMetersPerSecond");
        Double headingDegrees =
                readOptionalNumber(data, "headingDegrees");
        Double missionProgressPercent =
                readOptionalNumber(data, "missionProgressPercent");
        if (speedMetersPerSecond != null && speedMetersPerSecond < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "speedMetersPerSecond must not be negative");
        }
        if (headingDegrees != null
                && (headingDegrees < 0 || headingDegrees > 360)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "headingDegrees must be between 0 and 360");
        }
        if (headingDegrees != null && headingDegrees == 360) {
            headingDegrees = 0.0;
        }
        if (missionProgressPercent != null
                && (missionProgressPercent < 0
                        || missionProgressPercent > 100)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "missionProgressPercent must be between 0 and 100");
        }
        String flightState = data.get("flightState") == null
                ? null : data.get("flightState").toString()
                        .trim().toUpperCase(java.util.Locale.ROOT);
        if (flightState != null
                && !java.util.Set.of(
                        "IDLE", "IN_FLIGHT", "RETURNING_TO_BASE",
                        "OFFLINE", "LOW_BATTERY", "WAITING_FOR_RECOVERY",
                        "FAILED", "COMPLETED")
                        .contains(flightState)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid flightState");
        }
        String telemetrySource = data.get("telemetrySource") == null
                ? "HARDWARE"
                : data.get("telemetrySource").toString()
                        .trim().toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("HARDWARE", "SIMULATED")
                .contains(telemetrySource)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "telemetrySource must be HARDWARE or SIMULATED");
        }

        Map<String, Object> previousTelemetry =
                latestTelemetry.get(droneId);
        boolean telemetryIsFresh = !telemetryTime.isBefore(
                Instant.now().minusSeconds(offlineThresholdSeconds));
        boolean reconnected = telemetryIsFresh
                && previousTelemetry != null
                && ("OFFLINE".equals(
                        previousTelemetry.get("connectionStatus"))
                        || isTelemetryStale(previousTelemetry));
        boolean newlyOffline = !telemetryIsFresh
                && (previousTelemetry == null
                        || !"OFFLINE".equals(
                                previousTelemetry.get("connectionStatus")));

        boolean explicitlyOffline = "OFFLINE".equalsIgnoreCase(String.valueOf(data.get("connectionStatus")))
                || "OFFLINE".equalsIgnoreCase(String.valueOf(flightState))
                || DroneSimulationService.OFFLINE_DRONES.contains(droneId);
        boolean isConnected = telemetryIsFresh && !explicitlyOffline;
        boolean isLowBattery = batteryPercent <= lowBatteryThresholdPercent
                || DroneSimulationService.LOW_BATTERY_DRONES.contains(droneId);

        Map<String, Object> telemetry = new LinkedHashMap<>();

        telemetry.put("droneId", droneId);
        telemetry.put("latitude", latitude);
        telemetry.put("longitude", longitude);
        telemetry.put("altitude", explicitlyOffline ? 0.0 : altitude);
        telemetry.put("batteryPercent", batteryPercent);
        telemetry.put("timestamp", telemetryTime.toString());
        telemetry.put(
                "connectionStatus",
                isConnected ? "CONNECTED" : "OFFLINE");
        telemetry.put("telemetrySource", telemetrySource);
        if (speedMetersPerSecond != null) {
            telemetry.put("speedMetersPerSecond", explicitlyOffline ? 0.0 : speedMetersPerSecond);
        }
        if (headingDegrees != null) {
            telemetry.put("headingDegrees", headingDegrees);
        }
        Map<String, String> currentMission =
                missionStateService.getMissionForDrone(droneId);
        String currentMissionStatus = currentMission == null
                || currentMission.get("status") == null
                        ? "IDLE" : currentMission.get("status");
        telemetry.put("missionStatus", currentMissionStatus);
        if (currentMission != null) {
            telemetry.put("missionId", currentMission.get("missionId"));
            if (currentMission.get("currentStep") != null) {
                telemetry.put("currentStep", currentMission.get("currentStep"));
            }
            if (currentMission.get("packageId") != null) {
                telemetry.put("packageId", currentMission.get("packageId"));
            }
            if (currentMission.get("deliveryResult") != null) {
                telemetry.put("deliveryResult", currentMission.get("deliveryResult"));
            }
        }
        if (missionProgressPercent != null) {
            telemetry.put("missionProgressPercent", missionProgressPercent);
        }
        if (data.get("currentWaypoint") instanceof String currentWaypoint
                && !currentWaypoint.isBlank()) {
            telemetry.put("currentWaypoint", currentWaypoint);
        }
        telemetry.put(
                "flightState",
                explicitlyOffline || !telemetryIsFresh
                        ? "OFFLINE"
                        : isLowBattery
                                ? "LOW_BATTERY"
                                : (flightState != null && !flightState.isBlank() && !"OFFLINE".equalsIgnoreCase(flightState))
                                        ? flightState
                                        : deriveFlightState(
                                                currentMissionStatus, batteryPercent));

        TelemetryEntity entity = new TelemetryEntity(
                droneId,
                latitude,
                longitude,
                altitude,
                batteryPercent,
                telemetryTime.toString());
        entity.setSpeedMetersPerSecond(speedMetersPerSecond);
        entity.setHeadingDegrees(headingDegrees);
        entity.setMissionProgressPercent(missionProgressPercent);
        entity.setMissionId(currentMission == null
                ? null : currentMission.get("missionId"));
        entity.setCurrentWaypoint(
                (String) telemetry.get("currentWaypoint"));
        entity.setFlightState((String) telemetry.get("flightState"));
        entity.setTelemetrySource(telemetrySource);
        entity.setConnectionStatus(
                telemetryIsFresh ? "CONNECTED" : "OFFLINE");
        telemetryRepository.save(entity);
        latestTelemetry.put(droneId, telemetry);

        webSocketEventService.publishTelemetry(telemetry);
        if (newlyOffline) {
            signalDroneOffline(droneId);
            if (alertService != null) {
                alertService.createAlert(
                        "DRONE_OFFLINE",
                        "danger",
                        "Drone Offline",
                        droneId + " is offline / telemetry interrupted",
                        droneId,
                        currentMission != null ? currentMission.get("missionId") : null);
            }
        }

        boolean pausedWithoutPreviousTelemetry = currentMission != null
                && "PAUSED".equals(currentMission.get("status"))
                && previousTelemetry == null;
        if (telemetryIsFresh
                && (reconnected
                        || pausedWithoutPreviousTelemetry)) {
            signalDroneReconnected(droneId);
        }

        if (telemetryIsFresh) {
            triggerLowBatteryReturnToBase(droneId, batteryPercent);
        }

        return new LinkedHashMap<>(telemetry);
    }

    Map<String, Object> ingestSimulatedTelemetry(
            Map<String, Object> telemetry) {
        Map<String, Object> simulated = new LinkedHashMap<>(telemetry);
        simulated.put("telemetrySource", "SIMULATED");
        return receiveTelemetry(simulated);
    }

    Map<String, Object> getLatestTelemetry(String droneId) {
        Map<String, Object> telemetry = latestTelemetry.get(droneId);
        return telemetry == null
                ? null
                : new LinkedHashMap<>(telemetry);
    }

    void markSimulatedOffline(String droneId) {
        Map<String, Object> current = latestTelemetry.get(droneId);
        if (current == null
                || "OFFLINE".equals(current.get("connectionStatus"))) {
            return;
        }

        Map<String, Object> offline = new LinkedHashMap<>(current);
        offline.put("connectionStatus", "OFFLINE");
        offline.put("flightState", "OFFLINE");
        TelemetryEntity entity = toTelemetryEntity(droneId, offline);
        entity.setConnectionStatus("OFFLINE");
        telemetryRepository.save(entity);
        latestTelemetry.put(droneId, offline);
        webSocketEventService.publishTelemetry(offline);
        if (alertService != null) {
            alertService.createAlert(
                    "DRONE_OFFLINE",
                    "danger",
                    "Drone Offline",
                    droneId + " is offline / telemetry interrupted",
                    droneId,
                    null);
        }
    }

    void signalSimulatedMissionArrival(
            String droneId, String missionId, String arrivalState) {
        try {
            if ("STORM".equals(
                    missionStateService.getWorkflowType(missionId))) {
                DroneMissionWorkflow workflow =
                        workflowClient.newWorkflowStub(
                                DroneMissionWorkflow.class,
                                "drone-mission-" + missionId);
                if ("RETURN_TO_BASE".equals(arrivalState)) {
                    workflow.requestReturnedToBase();
                } else {
                    workflow.requestDeliveryArrived();
                }
            } else {
                NormalDeliveryWorkflow workflow =
                        workflowClient.newWorkflowStub(
                                NormalDeliveryWorkflow.class,
                                "normal-delivery-" + missionId);
                if ("RETURN_TO_BASE".equals(arrivalState)) {
                    workflow.requestReturnedToBase();
                } else {
                    workflow.requestDeliveryArrived();
                }
            }
        } catch (WorkflowNotFoundException exception) {
            logger.warn(
                    "Could not signal {} arrival for drone {} and mission {} "
                            + "because its workflow is no longer active",
                    arrivalState, droneId, missionId);
            if ("DELIVERY".equals(arrivalState)) {
                missionStateService.updateStep(missionId, "DELIVERED");
                missionStateService.updateStatus(missionId, "RETURNING_TO_BASE");
            } else if ("RETURN_TO_BASE".equals(arrivalState)) {
                missionStateService.updateStep(missionId, "COMPLETED");
                missionStateService.updateStatus(missionId, "COMPLETED");
            }
        } catch (RuntimeException exception) {
            logger.info(
                    "Advancing mission {} directly for arrival state: {}",
                    missionId, arrivalState);
            if ("DELIVERY".equals(arrivalState)) {
                missionStateService.updateStep(missionId, "DELIVERED");
                missionStateService.updateStatus(missionId, "RETURNING_TO_BASE");
            } else if ("RETURN_TO_BASE".equals(arrivalState)) {
                missionStateService.updateStep(missionId, "COMPLETED");
                missionStateService.updateStatus(missionId, "COMPLETED");
            }
        }
    }

    @Scheduled(fixedDelayString =
            "${aerosaga.telemetry.reconciliation-interval-millis:5000}")
    public void markStaleDronesOffline() {
        latestTelemetry.forEach((droneId, telemetry) -> {
            if (!isTelemetryStale(telemetry)
                    || "OFFLINE".equals(
                            telemetry.get("connectionStatus"))) {
                return;
            }

            Map<String, Object> offlineTelemetry =
                    new LinkedHashMap<>(telemetry);
            offlineTelemetry.put("connectionStatus", "OFFLINE");
            offlineTelemetry.put("flightState", "OFFLINE");

            if (latestTelemetry.replace(
                    droneId, telemetry, offlineTelemetry)) {
                TelemetryEntity entity =
                        toTelemetryEntity(droneId, offlineTelemetry);
                entity.setConnectionStatus("OFFLINE");
                try {
                    telemetryRepository.save(entity);
                } catch (RuntimeException failure) {
                    latestTelemetry.replace(
                            droneId, offlineTelemetry, telemetry);
                    throw failure;
                }
                webSocketEventService.publishTelemetry(offlineTelemetry);
                signalDroneOffline(droneId);
            }
        });
    }

    private void signalDroneOffline(String droneId) {
        Map<String, String> mission =
                missionStateService.getMissionForDrone(droneId);
        if (mission == null || !"IN_PROGRESS".equals(mission.get("status"))) {
            return;
        }

        String missionId = mission.get("missionId");
        if (missionId == null) {
            return;
        }

        if ("STORM".equals(
                missionStateService.getWorkflowType(missionId))) {
            return;
        }

        try {
            NormalDeliveryWorkflow workflow =
                    workflowClient.newWorkflowStub(
                            NormalDeliveryWorkflow.class,
                            "normal-delivery-" + missionId);
            workflow.requestOffline(reconnectionTimeoutSeconds);
        } catch (WorkflowNotFoundException exception) {
            logger.info(
                    "Mission {} no longer has an active workflow when "
                            + "drone {} telemetry timed out",
                    missionId, droneId);
        }
    }

    private void signalDroneReconnected(String droneId) {
        Map<String, String> mission =
                missionStateService.getMissionForDrone(droneId);
        if (mission == null) {
            return;
        }

        String missionId = mission.get("missionId");
        String status = mission.get("status");
        if (missionId == null
                || !("PAUSED".equals(status)
                        || "IN_PROGRESS".equals(status))) {
            return;
        }

        try {
            if ("STORM".equals(
                    missionStateService.getWorkflowType(missionId))) {
                DroneMissionWorkflow workflow =
                        workflowClient.newWorkflowStub(
                                DroneMissionWorkflow.class,
                                "drone-mission-" + missionId);
                workflow.requestReconnected();
            } else {
                NormalDeliveryWorkflow workflow =
                        workflowClient.newWorkflowStub(
                                NormalDeliveryWorkflow.class,
                                "normal-delivery-" + missionId);
                workflow.requestReconnected();
            }
        } catch (WorkflowNotFoundException exception) {
            logger.info(
                    "Mission {} no longer has an active workflow when "
                            + "drone {} reconnected",
                    missionId, droneId);
        }
    }

    private void triggerLowBatteryReturnToBase(
            String droneId,
            double batteryPercent) {

        if (batteryPercent > lowBatteryThresholdPercent) {
            return;
        }

        if (alertService != null) {
            alertService.createAlert(
                    "LOW_BATTERY",
                    "warning",
                    "Low Battery Warning",
                    droneId + " battery reached " + Math.round(batteryPercent) + "% (threshold " + (int) lowBatteryThresholdPercent + "%)",
                    droneId,
                    null);
        }

        Map<String, String> mission =
                missionStateService.getMissionForDrone(droneId);

        if (mission == null) {
            return;
        }

        String missionId = mission.get("missionId");
        String status = mission.get("status");

        if (missionId == null) {
            return;
        }

        if (status == null
                || !java.util.Set.of("PENDING", "IN_PROGRESS", "PAUSED")
                .contains(status)) {
            return;
        }

        String workflowType =
                missionStateService.getWorkflowType(missionId);
        if ("STORM".equals(workflowType)) {
            DroneMissionWorkflow workflow =
                    workflowClient.newWorkflowStub(
                            DroneMissionWorkflow.class,
                            "drone-mission-" + missionId);

            try {
                workflow.requestReturnToBase();
            } catch (WorkflowNotFoundException exception) {
                logger.warn(
                        "Could not return missing storm workflow for mission {}",
                        missionId);
            }

        } else {

            NormalDeliveryWorkflow workflow =
                    workflowClient.newWorkflowStub(
                            NormalDeliveryWorkflow.class,
                            "normal-delivery-" + missionId);

            try {
                workflow.requestReturnToBase();
            } catch (WorkflowNotFoundException exception) {
                logger.warn(
                        "Could not return missing delivery workflow for mission {}",
                        missionId);
            }
        }
    }
    private boolean isTelemetryStale(
            Map<String, Object> telemetry) {

        try {
            Object timestampValue = telemetry.get("timestamp");

            if (timestampValue == null) {
                return true;
            }

            Instant lastSeen = Instant.parse(timestampValue.toString());

            return lastSeen.isBefore(
                    Instant.now().minusSeconds(offlineThresholdSeconds));

        } catch (RuntimeException ex) {
            return true;
        }
    }

    private String deriveFlightState(
            String missionStatus, Object batteryValue) {
        if (batteryValue instanceof Number battery
                && battery.doubleValue() <= lowBatteryThresholdPercent) {
            return "LOW_BATTERY";
        }
        return switch (missionStatus) {
            case "IN_PROGRESS" -> "IN_FLIGHT";
            case "PAUSED" -> "WAITING_FOR_RECOVERY";
            case "RETURNING_TO_BASE" -> "RETURNING_TO_BASE";
            case "FAILED" -> "FAILED";
            case "COMPLETED" -> "COMPLETED";
            default -> "IDLE";
        };
    }

    private boolean droneIdExists(String droneId) {
        try {
            int number = Integer.parseInt(
                    droneId.substring("DRONE-".length()));

            return number >= 1 && number <= 50;

        } catch (NumberFormatException | IndexOutOfBoundsException ex) {
            return false;
        }
    }

    private double readNumber(
            Map<String, Object> data, String field) {

        Object value = data.get(field);

        if (!(value instanceof Number number)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A numeric value is required for " + field);
        }

        double result = number.doubleValue();

        if (!Double.isFinite(result)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A finite numeric value is required for " + field);
        }

        return result;
    }

    private Double readOptionalNumber(
            Map<String, Object> data, String field) {
        Object value = data.get(field);
        if (value == null) {
            return null;
        }
        if (!(value instanceof Number number)
                || !Double.isFinite(number.doubleValue())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A finite numeric value is required for " + field);
        }
        return number.doubleValue();
    }

    private TelemetryEntity toTelemetryEntity(
            String droneId, Map<String, Object> telemetry) {
        TelemetryEntity entity = new TelemetryEntity(
                droneId,
                ((Number) telemetry.get("latitude")).doubleValue(),
                ((Number) telemetry.get("longitude")).doubleValue(),
                ((Number) telemetry.get("altitude")).doubleValue(),
                ((Number) telemetry.get("batteryPercent")).doubleValue(),
                telemetry.get("timestamp").toString());
        entity.setSpeedMetersPerSecond(
                readOptionalNumber(telemetry, "speedMetersPerSecond"));
        entity.setHeadingDegrees(
                readOptionalNumber(telemetry, "headingDegrees"));
        entity.setMissionProgressPercent(
                readOptionalNumber(telemetry, "missionProgressPercent"));
        entity.setMissionId((String) telemetry.get("missionId"));
        entity.setCurrentWaypoint(
                (String) telemetry.get("currentWaypoint"));
        entity.setFlightState((String) telemetry.get("flightState"));
        entity.setTelemetrySource(String.valueOf(
                telemetry.getOrDefault(
                        "telemetrySource", "LEGACY_UNSPECIFIED")));
        entity.setConnectionStatus(String.valueOf(
                telemetry.getOrDefault("connectionStatus", "CONNECTED")));
        return entity;
    }
}
