package com.aerosaga.dronemissioncontrol;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;

@Service
public class DroneSimulationService {

    private static final Logger logger = LoggerFactory.getLogger(DroneSimulationService.class);
    private static final int FLEET_SIZE = 50;
    private static final double METERS_PER_DEGREE = 111_320.0;

    private final DroneController droneController;
    private final MissionStateService missionStateService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AlertService alertService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private WorkflowClient workflowClient;
    @Value("${aerosaga.temporal.task-queue:DRONE_MISSION_QUEUE}")
    private String taskQueue = "DRONE_MISSION_QUEUE";
    private final AtomicBoolean enabled;
    private final long intervalMillis;
    private final double speedMetersPerSecond;
    private final double batteryDrainPerSecond;
    private final long stormOfflineSeconds;
    @Value("${aerosaga.telemetry.offline-threshold-seconds:30}")
    private long offlineThresholdSeconds = 30;
    @Value("${aerosaga.battery.low-threshold-percent:20}")
    private double lowBatteryThresholdPercent = 20;
    private final Map<String, SimulatedDrone> drones = new ConcurrentHashMap<>();
    private final AtomicLong completedTicks = new AtomicLong();
    private final AtomicLong autoMissionTickCounter = new AtomicLong();

    public static final java.util.Set<String> OFFLINE_DRONES = java.util.Set.of("DRONE-014", "DRONE-028", "DRONE-042");
    public static final java.util.Set<String> LOW_BATTERY_DRONES = java.util.Set.of("DRONE-009", "DRONE-023");

    private static final java.util.List<String> AUTO_DESTINATIONS = java.util.List.of(
            "HITEC City Tech Hub",
            "Banjara Hills Medical Bay",
            "Gachibowli Logistics Center",
            "Jubilee Hills Delivery Bay",
            "Secunderabad Express Depot",
            "Madhapur Commerce Park",
            "Begumpet Cargo Hub");
    private volatile Instant lastTickAt;
    private volatile int lastTickDroneCount;
    private volatile int lastTickMovedDroneCount;
    private volatile String environmentMode = "NORMAL";

    public DroneSimulationService(
            DroneController droneController,
            MissionStateService missionStateService,
            @Value("${aerosaga.telemetry.simulator.enabled:true}") boolean enabled,
            @Value("${aerosaga.telemetry.simulator.interval-millis:1000}") long intervalMillis,
            @Value("${aerosaga.telemetry.simulator.speed-meters-per-second:8}") double speedMetersPerSecond,
            @Value("${aerosaga.telemetry.simulator.battery-drain-per-second:0.02}") double batteryDrainPerSecond,
            @Value("${aerosaga.telemetry.simulator.storm-offline-seconds:4}") long stormOfflineSeconds) {
        if (intervalMillis < 100 || !Double.isFinite(speedMetersPerSecond)
                || speedMetersPerSecond <= 0
                || !Double.isFinite(batteryDrainPerSecond)
                || batteryDrainPerSecond < 0 || stormOfflineSeconds < 0) {
            throw new IllegalArgumentException(
                    "Invalid drone telemetry simulator configuration.");
        }
        this.droneController = droneController;
        this.missionStateService = missionStateService;
        this.enabled = new AtomicBoolean(enabled);
        this.intervalMillis = intervalMillis;
        this.speedMetersPerSecond = speedMetersPerSecond;
        this.batteryDrainPerSecond = batteryDrainPerSecond;
        this.stormOfflineSeconds = stormOfflineSeconds;
    }

    public Map<String, Object> getStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("enabled", enabled.get());
        status.put("source", "SIMULATED");
        status.put("intervalMillis", intervalMillis);
        status.put("simulatedFleetSize", FLEET_SIZE);
        status.put("completedTicks", completedTicks.get());
        status.put("lastTickAt",
                lastTickAt == null ? null : lastTickAt.toString());
        status.put("lastTickDroneCount", lastTickDroneCount);
        status.put("lastTickMovedDroneCount", lastTickMovedDroneCount);
        status.put("environmentMode", environmentMode);
        return status;
    }

    public Map<String, Object> setEnvironmentMode(String mode) {
        String normalized = mode == null
                ? "NORMAL"
                : mode.trim().toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("NORMAL", "WIND", "RAIN", "STORM")
                .contains(normalized)) {
            throw new IllegalArgumentException(
                    "Environment mode must be NORMAL, WIND, RAIN, or STORM.");
        }
        environmentMode = normalized;
        return getStatus();
    }

    public Map<String, Object> start() {
        enabled.set(true);
        return getStatus();
    }

    public Map<String, Object> stop() {
        enabled.set(false);
        return getStatus();
    }

    private long lastAutonomousDispatchTick = 0;

    @jakarta.annotation.PostConstruct
    public void initializeSimulation() {
        if (enabled.get()) {
            tick(Instant.now());
        }
    }

    @Scheduled(fixedDelayString = "${aerosaga.telemetry.simulator.interval-millis:1000}")
    public void tick() {
        tick(Instant.now());
    }

    void tick(Instant now) {
        if (!enabled.get()) {
            return;
        }

        int updatedDrones = 0;
        int movedDrones = 0;
        for (int number = 1; number <= FLEET_SIZE; number++) {
            String droneId = String.format("DRONE-%03d", number);
            try {
                SimulationResult result = simulateDrone(droneId, now);
                if (result.updated()) {
                    updatedDrones++;
                }
                if (result.moved()) {
                    movedDrones++;
                }
            } catch (RuntimeException failure) {
                logger.error(
                        "Could not simulate telemetry for {} at {}",
                        droneId, now, failure);
            }
        }
        lastTickAt = now;
        lastTickDroneCount = updatedDrones;
        lastTickMovedDroneCount = movedDrones;
        completedTicks.incrementAndGet();

        // Autonomously keep controlled background drones active at staggered intervals
        manageAutonomousFleet(now);
    }

    private void manageAutonomousFleet(Instant now) {
        try {
            long currentTick = completedTicks.get();

            // 1. Enforce staggered intervals: at least 9 ticks (~9 seconds) between
            // dispatches
            if (lastAutonomousDispatchTick > 0 && (currentTick - lastAutonomousDispatchTick) < 9) {
                return;
            }

            // 2. Maintain a maximum of 3 active autonomous missions simultaneously
            long activeCount = missionStateService.getAllMissions().stream()
                    .filter(m -> {
                        String s = m.get("status");
                        return "IN_PROGRESS".equals(s)
                                || "RETURNING_TO_BASE".equals(s)
                                || "PENDING".equals(s);
                    }).count();

            if (activeCount >= 3) {
                return;
            }

            // Pool of autonomous drones (DRONE-001 is kept clean and idle for user tasks!)
            int[] candidateNumbers = { 2, 4, 6, 8, 3, 5, 7, 10, 11, 12, 13, 15, 16, 17, 19, 21, 24, 26 };
            for (int number : candidateNumbers) {
                if (activeCount >= 3) {
                    break;
                }
                String candidateId = String.format("DRONE-%03d", number);
                if (OFFLINE_DRONES.contains(candidateId) || LOW_BATTERY_DRONES.contains(candidateId)) {
                    continue;
                }

                Map<String, String> existing = missionStateService.getMissionForDrone(candidateId);
                String st = existing == null ? null : existing.get("status");
                boolean isBusy = st != null && ("IN_PROGRESS".equals(st)
                        || "RETURNING_TO_BASE".equals(st)
                        || "PENDING".equals(st)
                        || "PAUSED".equals(st));
                if (isBusy) {
                    continue;
                }

                SimulatedDrone simDrone = drones.get(candidateId);
                if (simDrone != null) {
                    if (simDrone.battery < 35.0) {
                        continue;
                    }
                    if (simDrone.speed > 0.01 || simDrone.altitude > 0.01 || simDrone.landingTicksLeft > 0) {
                        continue;
                    }
                }

                String autoMissionId = "auto-" + java.util.UUID.randomUUID().toString().substring(0, 8);
                int destIndex = (int) (Math.abs(System.currentTimeMillis() / 1000 + number * 7)
                        % AUTO_DESTINATIONS.size());
                String dest = AUTO_DESTINATIONS.get(destIndex);
                String pkg = "PKG-AUTO-" + (1000 + (int) (Math.random() * 9000));
                missionStateService.createMission(
                        autoMissionId, candidateId, dest, "NORMAL", pkg, "normal-delivery-" + autoMissionId);
                missionStateService.updateStatus(autoMissionId, "IN_PROGRESS");
                missionStateService.updateStep(autoMissionId, "EN_ROUTE");
                if (workflowClient != null) {
                    try {
                        NormalDeliveryWorkflow workflow =
                                workflowClient.newWorkflowStub(
                                        NormalDeliveryWorkflow.class,
                                        WorkflowOptions.newBuilder()
                                                .setTaskQueue(taskQueue)
                                                .setWorkflowId("normal-delivery-" + autoMissionId)
                                                .build());
                        WorkflowClient.start(workflow::deliverMission, autoMissionId);
                    } catch (Exception ex) {
                        logger.warn("Could not start Temporal workflow for autonomous mission {}: {}", autoMissionId, ex.getMessage());
                    }
                }
                lastAutonomousDispatchTick = currentTick;
                logger.info("Launched autonomous background mission {} for {} towards {}", autoMissionId, candidateId,
                        dest);
                break; // Stagger: dispatch exactly one drone per interval
            }
        } catch (RuntimeException ex) {
            logger.warn("Could not coordinate autonomous background missions: {}", ex.getMessage());
        }
    }

    private SimulationResult simulateDrone(String droneId, Instant now) {
        Map<String, Object> previous = droneController.getLatestTelemetry(droneId);
        if (previous != null
                && !"SIMULATED".equals(previous.get("telemetrySource"))) {
            return new SimulationResult(false, false);
        }

        Map<String, String> mission = missionStateService.getMissionForDrone(droneId);
        String rawStatus = mission == null ? null : mission.get("status");
        String missionStatus = (rawStatus == null || rawStatus.isBlank()) ? "IDLE" : rawStatus;
        boolean activeMission = "PENDING".equals(missionStatus)
                || "IN_PROGRESS".equals(missionStatus)
                || "PAUSED".equals(missionStatus)
                || "RETURNING_TO_BASE".equals(missionStatus);
        boolean resetStaleIdlePosition = !activeMission
                && previous != null
                && "SIMULATED".equals(previous.get("telemetrySource"))
                && (isTelemetryStale(previous, now) || isFarFromDepot(previous));
        SimulatedDrone drone = drones.computeIfAbsent(
                droneId, id -> createDrone(
                        id, previous, now, resetStaleIdlePosition,
                        missionStatus, mission));

        // 1. Realistic Offline Drones Simulation
        if (OFFLINE_DRONES.contains(droneId)) {
            drone.speed = 0.0;
            drone.altitude = 0.0;
            droneController.markSimulatedOffline(droneId);
            Map<String, Object> telemetry = createTelemetry(
                    droneId, null, "IDLE", "OFFLINE", drone, now);
            telemetry.put("connectionStatus", "OFFLINE");
            droneController.ingestSimulatedTelemetry(telemetry);
            drone.lastUpdated = now;
            return new SimulationResult(true, false);
        }

        // 2. Realistic Low Battery Drones Simulation
        if (LOW_BATTERY_DRONES.contains(droneId)) {
            drone.battery = droneId.equals("DRONE-009") ? 14.8 : 17.2;
            drone.speed = 0.0;
            drone.altitude = 0.0;
            Map<String, Object> telemetry = createTelemetry(
                    droneId, null, "IDLE", "LOW_BATTERY", drone, now);
            droneController.ingestSimulatedTelemetry(telemetry);
            drone.lastUpdated = now;
            return new SimulationResult(true, false);
        }

        double previousLatitude = drone.latitude;
        double previousLongitude = drone.longitude;
        double elapsedSeconds = Math.max(
                0,
                Duration.between(drone.lastUpdated, now).toMillis()
                        / 1000.0);
        String missionId = mission == null
                ? null
                : mission.get("missionId");

        if ("PAUSED".equals(missionStatus)) {
            boolean published = handlePausedMission(droneId, drone, missionId, now);
            drone.lastUpdated = now;
            return new SimulationResult(
                    published,
                    published && hasMoved(
                            previousLatitude, previousLongitude, drone));
        }

        drone.pausedMissionId = null;
        drone.pausedAt = null;
        boolean arrived = false;
        String arrivalState = null;

        if ("IN_PROGRESS".equals(missionStatus)) {
            updateDeliveryTarget(drone, droneId, missionId, mission);

            // 3. Technical Abort Simulation: DRONE-007 encounters simulated motor variance
            // during flight and aborts to base
            if ("DRONE-007".equals(droneId) && drone.missionProgressPercent > 45.0
                    && !drone.hasTriggeredTechnicalAbort) {
                drone.hasTriggeredTechnicalAbort = true;
                missionStateService.updateStep(missionId, "ABORTED");
                missionStateService.updateStatus(missionId, "RETURNING_TO_BASE");
                if (alertService != null) {
                    alertService.createAlert(
                            "EMERGENCY_ABORT",
                            "danger",
                            "Technical Abort - Motor Variance",
                            droneId + " detected Motor #2 RPM variance at 20m altitude. Automated emergency Safe Return-to-Base engaged.",
                            droneId,
                            missionId);
                }
                logger.warn("Technical anomaly triggered emergency abort for {} on mission {}", droneId, missionId);
            } else if (drone.deliveryHoverTicksLeft > 0) {
                // Drone is hovering at delivery location (target: 3-5s confirmation)
                drone.speed = 0.0;
                drone.altitude = 20.0;
                drone.deliveryHoverTicksLeft--;
                if (drone.deliveryHoverTicksLeft == 3) {
                    missionStateService.updateStep(missionId, "ARRIVED");
                } else if (drone.deliveryHoverTicksLeft == 2) {
                    missionStateService.updateStep(missionId, "PACKAGE_DELIVERY");
                } else if (drone.deliveryHoverTicksLeft == 1) {
                    missionStateService.updateStep(missionId, "DELIVERED");
                } else if (drone.deliveryHoverTicksLeft == 0) {
                    arrivalState = "DELIVERY";
                    missionStateService.updateStep(missionId, "DELIVERED");
                    missionStateService.updateStatus(missionId, "RETURNING_TO_BASE");
                    int droneNumber = Integer.parseInt(droneId.substring(6));
                    double[] homePosition = DroneCoordinates.initialPosition(droneNumber);
                    setMissionTarget(
                            drone,
                            missionId,
                            "HOME_BASE",
                            homePosition[0],
                            homePosition[1]);
                }
            } else {
                double factor = switch (environmentMode) {
                    case "WIND" -> 0.85;
                    case "RAIN" -> 0.75;
                    case "STORM" -> 0.55;
                    default -> 1.0;
                };
                double legDistance = drone.legDistanceMeters > 0 ? drone.legDistanceMeters : 6000.0;
                // Target: approx 38s outbound flight (35-45s readable demo)
                double legSpeed = legDistance / 38.0;
                arrived = move(
                        drone,
                        drone.targetLatitude,
                        drone.targetLongitude,
                        elapsedSeconds,
                        legSpeed * factor);
                if (arrived) {
                    // Arrived at destination: initiate 4-second delivery hover
                    drone.deliveryHoverTicksLeft = 4;
                    drone.speed = 0.0;
                    missionStateService.updateStep(missionId, "ARRIVED");
                }
            }
            updateMissionProgress(drone, missionStatus);
        } else if ("RETURNING_TO_BASE".equals(missionStatus)) {
            int droneNumber = Integer.parseInt(droneId.substring(6));
            double[] homePosition = DroneCoordinates.initialPosition(droneNumber);
            setMissionTarget(
                    drone,
                    missionId,
                    "HOME_BASE",
                    homePosition[0],
                    homePosition[1]);

            if (drone.landingTicksLeft > 0) {
                // Drone is at Home Base performing visible landing descent (approx 3s)
                drone.speed = 0.0;
                drone.landingTicksLeft--;
                drone.altitude = Math.max(0.0, drone.landingTicksLeft * 6.5);
                missionStateService.updateStep(missionId, "DOCKING");
                if (drone.landingTicksLeft == 0) {
                    arrivalState = "RETURN_TO_BASE";
                    drone.altitude = 0.0;
                    drone.speed = 0.0;
                    drone.hasTriggeredTechnicalAbort = false;
                    drone.missionProgressPercent = 100.0;
                    drone.maxRecordedProgressPercent = 0.0;
                    drone.targetMissionId = null;
                    drone.targetLeg = null;
                    if (missionId != null) {
                        missionStateService.updateStep(missionId, "COMPLETED");
                        missionStateService.updateStatus(missionId, "COMPLETED");
                    }
                }
            } else {
                double factor = switch (environmentMode) {
                    case "WIND" -> 0.85;
                    case "RAIN" -> 0.75;
                    case "STORM" -> 0.55;
                    default -> 1.0;
                };
                double legDistance = drone.legDistanceMeters > 0 ? drone.legDistanceMeters : 6000.0;
                // Target: approx 38s return flight (35-45s readable demo)
                double legSpeed = legDistance / 38.0;
                arrived = move(
                        drone,
                        homePosition[0],
                        homePosition[1],
                        elapsedSeconds,
                        legSpeed * factor);
                if (arrived) {
                    // Reached home base: initiate visible landing/docking transition (3s)
                    drone.landingTicksLeft = 3;
                    drone.speed = 0.0;
                    missionStateService.updateStep(missionId, "DOCKING");
                }
            }
            updateMissionProgress(drone, missionStatus);
        } else {
            if (!java.util.Set.of(
                    "COMPLETED", "FAILED", "ABORTED", "CANCELLED")
                    .contains(missionStatus)) {
                drone.targetMissionId = null;
                drone.targetLeg = null;
                drone.missionProgressPercent = 0.0;
                drone.maxRecordedProgressPercent = 0.0;
                drone.currentWaypoint = null;
            }
            drone.speed = 0.0;
            drone.altitude = 0.0;
            drone.deliveryHoverTicksLeft = 0;
            drone.landingTicksLeft = 0;
        }

        if (LOW_BATTERY_DRONES.contains(droneId)) {
            drone.battery = droneId.equals("DRONE-009") ? 14.8 : 17.2;
            drone.speed = 0.0;
            drone.altitude = 0.0;
        } else if (drone.speed > 0 || drone.deliveryHoverTicksLeft > 0) {
            if (drone.landingTicksLeft == 0) {
                drone.altitude = 20.0;
            }
            drone.battery = Math.max(
                    0.0,
                    drone.battery
                            - batteryDrainPerSecond
                                    * elapsedSeconds);
        } else if (drone.landingTicksLeft > 0) {
            // Altitude is handled by landing descent
        } else {
            drone.altitude = 0.0;
            // Docked drones slowly recharge when resting at depot
            drone.battery = Math.min(100.0, drone.battery + 0.15 * elapsedSeconds);
        }
        drone.lastUpdated = now;

        if ("IN_PROGRESS".equals(missionStatus)
                || "RETURNING_TO_BASE".equals(missionStatus)) {
            drone.currentWaypoint = drone.targetLeg;
        } else if (!java.util.Set.of(
                "COMPLETED", "FAILED", "ABORTED", "CANCELLED")
                .contains(missionStatus)) {
            drone.currentWaypoint = null;
        }
        String flightState = flightState(missionStatus, drone.battery);
        droneController.ingestSimulatedTelemetry(
                createTelemetry(droneId, missionId, missionStatus,
                        flightState, drone, now));
        if (arrivalState != null && missionId != null) {
            String arrivalKey = arrivalState + ":" + missionId;
            if (!arrivalKey.equals(drone.signaledArrival)) {
                droneController.signalSimulatedMissionArrival(
                        droneId, missionId, arrivalState);
                drone.signaledArrival = arrivalKey;
            }
        }
        return new SimulationResult(
                true, hasMoved(previousLatitude, previousLongitude, drone));
    }

    private boolean handlePausedMission(
            String droneId,
            SimulatedDrone drone,
            String missionId,
            Instant now) {
        if (!java.util.Objects.equals(drone.pausedMissionId, missionId)) {
            drone.pausedMissionId = missionId;
            drone.pausedAt = now;
            drone.reconnectedFromPause = false;
        }

        if (!drone.reconnectedFromPause) {
            droneController.markSimulatedOffline(droneId);
            long offlineSeconds = Duration.between(
                    drone.pausedAt, now).getSeconds();
            if (offlineSeconds < stormOfflineSeconds) {
                return false;
            }
            drone.reconnectedFromPause = true;
        }

        drone.speed = 0.0;
        drone.altitude = 0.0;
        drone.currentWaypoint = drone.targetLeg;
        droneController.ingestSimulatedTelemetry(
                createTelemetry(
                        droneId, missionId, "PAUSED",
                        "WAITING_FOR_RECOVERY", drone, now));
        return true;
    }

    private void updateDeliveryTarget(
            SimulatedDrone drone,
            String droneId,
            String missionId,
            Map<String, String> mission) {
        double[] target = DroneCoordinates.missionDestination(
                droneId,
                missionId,
                mission == null ? "" : mission.get("destination"));
        setMissionTarget(
                drone, missionId, "DELIVERY_DESTINATION",
                target[0], target[1]);
    }

    private void setMissionTarget(
            SimulatedDrone drone,
            String missionId,
            String leg,
            double latitude,
            double longitude) {
        if (java.util.Objects.equals(drone.targetMissionId, missionId)
                && java.util.Objects.equals(drone.targetLeg, leg)) {
            return;
        }
        boolean isNewMission = !java.util.Objects.equals(drone.targetMissionId, missionId);
        if (isNewMission) {
            drone.missionProgressPercent = 0.0;
            drone.maxRecordedProgressPercent = 0.0;
            drone.deliveryHoverTicksLeft = 0;
            drone.landingTicksLeft = 0;
        }
        drone.targetMissionId = missionId;
        drone.targetLeg = leg;
        drone.targetLatitude = latitude;
        drone.targetLongitude = longitude;
        drone.legDistanceMeters = distanceMeters(
                drone.latitude, drone.longitude, latitude, longitude);
    }

    private void updateMissionProgress(SimulatedDrone drone, String missionStatus) {
        if ("COMPLETED".equals(missionStatus)) {
            drone.missionProgressPercent = 100.0;
            drone.maxRecordedProgressPercent = 0.0;
            return;
        }
        if ("CANCELLED".equals(missionStatus) || "FAILED".equals(missionStatus) || "ABORTED".equals(missionStatus)) {
            drone.missionProgressPercent = Math.min(80.0, Math.max(0.0, drone.missionProgressPercent));
            return;
        }

        double calc = 0.0;
        if ("IN_PROGRESS".equals(missionStatus)) {
            if (drone.deliveryHoverTicksLeft > 0) {
                // Delivery hover: 48% to 54%
                int stepIdx = 4 - drone.deliveryHoverTicksLeft; // 0, 1, 2, 3
                calc = 48.0 + (stepIdx * 1.5);
            } else {
                // Outbound flight: 0% to 48%
                double remaining = distanceMeters(
                        drone.latitude, drone.longitude,
                        drone.targetLatitude, drone.targetLongitude);
                double legDist = drone.legDistanceMeters > 0.01 ? drone.legDistanceMeters : 6000.0;
                double fraction = Math.min(1.0, Math.max(0.0, 1.0 - remaining / legDist));
                calc = 48.0 * fraction;
            }
        } else if ("RETURNING_TO_BASE".equals(missionStatus)) {
            if (drone.landingTicksLeft > 0) {
                // Landing: 95% to 99%
                int stepIdx = 3 - drone.landingTicksLeft; // 0, 1, 2
                calc = 95.0 + (stepIdx * 1.5);
            } else {
                // Return flight: 54% to 95%
                double remaining = distanceMeters(
                        drone.latitude, drone.longitude,
                        drone.targetLatitude, drone.targetLongitude);
                double legDist = drone.legDistanceMeters > 0.01 ? drone.legDistanceMeters : 6000.0;
                double fraction = Math.min(1.0, Math.max(0.0, 1.0 - remaining / legDist));
                calc = 54.0 + (41.0 * fraction);
            }
        }

        drone.maxRecordedProgressPercent = Math.max(drone.maxRecordedProgressPercent, calc);
        drone.missionProgressPercent = Math.min(99.0, Math.max(0.0, drone.maxRecordedProgressPercent));
    }

    private double distanceMeters(
            double fromLatitude,
            double fromLongitude,
            double toLatitude,
            double toLongitude) {
        double north = (toLatitude - fromLatitude) * 111_320.0;
        double east = (toLongitude - fromLongitude)
                * 111_320.0
                * Math.cos(Math.toRadians(fromLatitude));
        return Math.hypot(north, east);
    }

    private String flightState(String missionStatus, double battery) {
        if (battery <= lowBatteryThresholdPercent) {
            return "LOW_BATTERY";
        }
        return switch (missionStatus) {
            case "IN_PROGRESS" -> "IN_FLIGHT";
            case "RETURNING_TO_BASE" -> "RETURNING_TO_BASE";
            case "PAUSED" -> "WAITING_FOR_RECOVERY";
            case "FAILED" -> "FAILED";
            case "COMPLETED" -> "COMPLETED";
            default -> "IDLE";
        };
    }

    private Map<String, Object> createTelemetry(
            String droneId,
            String missionId,
            String missionStatus,
            String flightState,
            SimulatedDrone drone,
            Instant now) {
        Map<String, Object> telemetry = new LinkedHashMap<>();
        telemetry.put("droneId", droneId);
        telemetry.put("latitude", drone.latitude);
        telemetry.put("longitude", drone.longitude);
        telemetry.put("altitude", drone.altitude);
        telemetry.put("batteryPercent", drone.battery);
        int dNum = 1;
        try {
            dNum = Integer.parseInt(droneId.substring(6));
        } catch (Exception ignored) {
        }
        // Plausible commercial drone cruise speed (18-24 m/s) when airborne; 0 m/s when
        // hovering, dropping, or landing
        double reportedSpeed = (drone.speed > 0.01 && drone.altitude > 2.0 && drone.deliveryHoverTicksLeft == 0
                && drone.landingTicksLeft == 0)
                        ? (19.2 + ((dNum * 7) % 5) * 0.8)
                        : 0.0;
        telemetry.put("speedMetersPerSecond", reportedSpeed);
        telemetry.put("headingDegrees", drone.heading);
        telemetry.put("timestamp", now.toString());
        telemetry.put("missionStatus", missionStatus);
        telemetry.put("flightState", flightState);
        if (missionId != null) {
            telemetry.put("missionId", missionId);
        }
        if (drone.currentWaypoint != null) {
            telemetry.put("currentWaypoint", drone.currentWaypoint);
        }
        if (missionId != null || drone.currentWaypoint != null) {
            telemetry.put(
                    "missionProgressPercent",
                    drone.missionProgressPercent);
        }
        if ("IN_PROGRESS".equals(missionStatus) || "PAUSED".equals(missionStatus)) {
            telemetry.put("waypoints", java.util.List.of(Map.of(
                    "name", "DELIVERY_DESTINATION",
                    "latitude", drone.targetLatitude,
                    "longitude", drone.targetLongitude,
                    "altitude", 20.0)));
        } else if ("RETURNING_TO_BASE".equals(missionStatus)) {
            telemetry.put("waypoints", java.util.List.of(Map.of(
                    "name", "HOME_BASE",
                    "latitude", drone.targetLatitude,
                    "longitude", drone.targetLongitude,
                    "altitude", 0.0)));
        }
        return telemetry;
    }

    private boolean move(
            SimulatedDrone drone,
            double targetLatitude,
            double targetLongitude,
            double elapsedSeconds,
            double movementSpeed) {
        double north = (targetLatitude - drone.latitude)
                * METERS_PER_DEGREE;
        double east = (targetLongitude - drone.longitude)
                * METERS_PER_DEGREE
                * Math.cos(Math.toRadians(drone.latitude));
        double distance = Math.hypot(north, east);
        if (distance < 0.01) {
            drone.latitude = targetLatitude;
            drone.longitude = targetLongitude;
            drone.speed = 0.0;
            drone.altitude = 0.0;
            return true;
        }

        drone.heading = (Math.toDegrees(Math.atan2(east, north)) + 360)
                % 360;
        double step = Math.min(
                distance,
                movementSpeed * elapsedSeconds);
        if (step >= distance) {
            drone.latitude = targetLatitude;
            drone.longitude = targetLongitude;
            drone.speed = 0.0;
            drone.altitude = 0.0;
            return true;
        }
        drone.latitude += north / distance * step / METERS_PER_DEGREE;
        drone.longitude += east / distance * step
                / (METERS_PER_DEGREE
                        * Math.cos(Math.toRadians(drone.latitude)));
        drone.speed = movementSpeed;
        drone.altitude = 20.0;
        return false;
    }

    private SimulatedDrone createDrone(
            String droneId,
            Map<String, Object> latest,
            Instant now,
            boolean resetStaleIdlePosition,
            String missionStatus,
            Map<String, String> mission) {
        int number = Integer.parseInt(droneId.substring(6));
        double[] homePosition = DroneCoordinates.initialPosition(number);
        SimulatedDrone drone = new SimulatedDrone();
        if (latest == null && "RETURNING_TO_BASE".equals(missionStatus)) {
            double[] deliveryPos = DroneCoordinates.missionDestination(
                    droneId,
                    mission == null ? null : mission.get("missionId"),
                    mission == null ? null : mission.get("destination"));
            drone.latitude = deliveryPos[0];
            drone.longitude = deliveryPos[1];
            drone.altitude = 20.0;
            drone.speed = speedMetersPerSecond;
            drone.heading = 0.0;
        } else {
            boolean useHome = latest == null || resetStaleIdlePosition
                    || isFarFromDepot(latest);
            drone.latitude = useHome || !(latest.get("latitude") instanceof Number latitude)
                    ? homePosition[0]
                    : latitude.doubleValue();
            drone.longitude = useHome || !(latest.get("longitude") instanceof Number longitude)
                    ? homePosition[1]
                    : longitude.doubleValue();
            drone.heading = latest != null && !useHome
                    && latest.get("headingDegrees") instanceof Number heading
                            ? heading.doubleValue()
                            : 0.0;
            drone.altitude = latest != null && !useHome
                    && latest.get("altitude") instanceof Number altitude
                            ? altitude.doubleValue()
                            : 0.0;
            drone.speed = latest != null && !useHome
                    && latest.get("speedMetersPerSecond") instanceof Number speed
                            ? speed.doubleValue()
                            : 0.0;
        }
        if (LOW_BATTERY_DRONES.contains(droneId)) {
            drone.battery = droneId.equals("DRONE-009") ? 14.8 : 17.2;
        } else {
            drone.battery = latest != null
                    && latest.get("batteryPercent") instanceof Number battery
                            ? battery.doubleValue()
                            : 75.0 + ((number * 37) % 22);
        }
        drone.lastUpdated = now.minusMillis(intervalMillis);
        return drone;
    }

    private boolean isFarFromDepot(Map<String, Object> telemetry) {
        if (telemetry == null) {
            return false;
        }
        Object latObj = telemetry.get("latitude");
        Object lonObj = telemetry.get("longitude");
        if (!(latObj instanceof Number latNum) || !(lonObj instanceof Number lonNum)) {
            return false;
        }
        double north = (latNum.doubleValue() - DroneCoordinates.BASE_LATITUDE) * METERS_PER_DEGREE;
        double east = (lonNum.doubleValue() - DroneCoordinates.BASE_LONGITUDE)
                * METERS_PER_DEGREE
                * Math.cos(Math.toRadians(DroneCoordinates.BASE_LATITUDE));
        return Math.hypot(north, east) > 200.0;
    }

    private boolean isTelemetryStale(
            Map<String, Object> telemetry, Instant now) {
        try {
            Object timestamp = telemetry.get("timestamp");
            return timestamp == null
                    || Instant.parse(timestamp.toString()).isBefore(
                            now.minusSeconds(offlineThresholdSeconds));
        } catch (RuntimeException exception) {
            return true;
        }
    }

    private boolean hasMoved(
            double previousLatitude,
            double previousLongitude,
            SimulatedDrone drone) {
        return Double.compare(previousLatitude, drone.latitude) != 0
                || Double.compare(previousLongitude, drone.longitude) != 0;
    }

    private static final class SimulatedDrone {
        private double latitude;
        private double longitude;
        private double targetLatitude;
        private double targetLongitude;
        private double battery;
        private double speed;
        private double heading;
        private double altitude;
        private double legDistanceMeters;
        private double missionProgressPercent;
        private String targetMissionId;
        private String targetLeg;
        private String currentWaypoint;
        private String pausedMissionId;
        private Instant pausedAt;
        private Instant lastUpdated;
        private boolean reconnectedFromPause;
        private String signaledArrival;
        private boolean hasTriggeredTechnicalAbort;
        private int deliveryHoverTicksLeft = 0;
        private int landingTicksLeft = 0;
        private double maxRecordedProgressPercent = 0.0;
    }

    private record SimulationResult(boolean updated, boolean moved) {
    }
}
