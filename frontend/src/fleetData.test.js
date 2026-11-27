import { describe, expect, it } from "vitest";
import { normalizeDrone } from "./fleetData";

describe("normalizeDrone", () => {
  it("preserves backend mission, flight, and waypoint telemetry", () => {
    const drone = normalizeDrone({
      droneId: "DRONE-007",
      latitude: 17.4,
      longitude: 78.5,
      batteryPercent: 64,
      speedMetersPerSecond: 8,
      headingDegrees: 120,
      connectionStatus: "CONNECTED",
      telemetrySource: "SIMULATED",
      missionStatus: "IN_PROGRESS",
      missionId: "mission-7",
      destination: "Zone E",
      missionProgressPercent: 42.5,
      currentWaypoint: "DELIVERY_DESTINATION",
      flightState: "IN_FLIGHT",
      waypoints: [{ latitude: 17.41, longitude: 78.51 }],
    });

    expect(drone).toMatchObject({
      id: "DRONE-007",
      lat: 17.4,
      lon: 78.5,
      speed: 8,
      heading: 120,
      currentMission: "mission-7",
      missionDestination: "Zone E",
      missionProgressPercent: 42.5,
      currentWaypoint: "DELIVERY_DESTINATION",
      flightState: "IN_FLIGHT",
      status: "In Flight",
      telemetrySource: "SIMULATED",
    });
    expect(drone.waypoints).toHaveLength(1);
  });

  it("normalizes drone during return-to-base and delivery confirmation stages", () => {
    const drone = normalizeDrone({
      droneId: "DRONE-001",
      latitude: 17.39,
      longitude: 78.49,
      batteryPercent: 78,
      connectionStatus: "CONNECTED",
      telemetrySource: "SIMULATED",
      missionStatus: "RETURNING_TO_BASE",
      flightState: "RETURNING_TO_BASE",
      missionId: "mission-rtb",
      packageId: "PKG-999",
      deliveryResult: "CONFIRMED",
      currentStep: "RETURN_TO_BASE",
      currentWaypoint: "HOME_BASE",
      missionProgressPercent: 60,
    });

    expect(drone).toMatchObject({
      id: "DRONE-001",
      status: "Returning to Base",
      missionStatus: "RETURNING_TO_BASE",
      flightState: "RETURNING_TO_BASE",
      currentMission: "mission-rtb",
      packageId: "PKG-999",
      deliveryResult: "CONFIRMED",
      currentStep: "RETURN_TO_BASE",
      currentWaypoint: "HOME_BASE",
      missionProgressPercent: 60,
    });
  });

  it("normalizes drone when mission reaches completed status", () => {
    const drone = normalizeDrone({
      droneId: "DRONE-002",
      latitude: 17.385,
      longitude: 78.4867,
      batteryPercent: 85,
      connectionStatus: "CONNECTED",
      telemetrySource: "SIMULATED",
      missionStatus: "COMPLETED",
      flightState: "COMPLETED",
      missionId: "mission-done",
      packageId: "PKG-100",
      deliveryResult: "CONFIRMED",
      currentStep: "COMPLETED",
    });

    expect(drone).toMatchObject({
      id: "DRONE-002",
      status: "Online",
      missionStatus: "COMPLETED",
      currentMission: "mission-done",
      deliveryResult: "CONFIRMED",
      currentStep: "COMPLETED",
    });
  });
});
