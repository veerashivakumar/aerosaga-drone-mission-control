import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import { Client } from "@stomp/stompjs";
import SockJS from "sockjs-client";
import { apiFetch } from "./api";

export const BASE_LOCATION = {
  name: "Hyderabad Base",
  latitude: 17.3850,
  longitude: 78.4867,
};

export const ACTIVE_STATUSES = [
  "PENDING", "IN_PROGRESS", "PAUSED", "RETURNING_TO_BASE",
];
export const TERMINAL_FAILURE_STATUSES = ["FAILED", "ABORTED", "CANCELLED"];

export function formatShortId(droneId) {
  if (!droneId) return "D-??";
  const str = String(droneId).trim();
  const match = str.match(/DRONE-0*(\d+)/i);
  if (match) {
    const num = parseInt(match[1], 10);
    return `D-${String(num).padStart(2, "0")}`;
  }
  return str;
}

function getFlightState(missionStatus, connectionStatus, lowBattery) {
  if (connectionStatus === "OFFLINE") return "OFFLINE";
  switch (String(missionStatus || "").toUpperCase()) {
    case "IN_PROGRESS":
      return lowBattery ? "LOW_BATTERY" : "IN_FLIGHT";
    case "PAUSED":
      return "WAITING_FOR_RECOVERY";
    case "RETURNING_TO_BASE":
      return "RETURNING_TO_BASE";
    case "FAILED":
      return "FAILED";
    case "COMPLETED":
      return "COMPLETED";
    default:
      return lowBattery ? "LOW_BATTERY" : "IDLE";
  }
}

/** Round float to 1 decimal place or integer */
export function roundNumber(val, decimals = 1) {
  if (val === null || val === undefined || val === "") return null;
  const num = Number(val);
  if (!Number.isFinite(num)) return null;
  const factor = Math.pow(10, decimals);
  const rounded = Math.round(num * factor) / factor;
  return rounded;
}

export function formatBattery(battery) {
  if (battery === null || battery === undefined || battery === "") return "--";
  const num = Number(battery);
  if (!Number.isFinite(num)) return "--";
  const rounded = Math.round(num * 10) / 10;
  return `${rounded % 1 === 0 ? rounded.toFixed(0) : rounded.toFixed(1)}%`;
}

/** Stable sorting for missions: newest first (by reliable timestamp) */
export function sortMissionsNewestFirst(missionsList) {
  if (!Array.isArray(missionsList)) return [];
  return [...missionsList].sort((a, b) => {
    const timeA = a.createdAt ? new Date(a.createdAt).getTime() : (a.timestamp ? new Date(a.timestamp).getTime() : 0);
    const timeB = b.createdAt ? new Date(b.createdAt).getTime() : (b.timestamp ? new Date(b.timestamp).getTime() : 0);
    if (timeA !== timeB) {
      return timeB - timeA;
    }
    return String(b.missionId || "").localeCompare(String(a.missionId || ""));
  });
}

/** Maps a backend drone payload to the UI shape with realistic, consistent statuses. */
export const normalizeDrone = (item = {}) => {
  const droneId = item.droneId || item.id || "UNKNOWN";
  const toNumberOrNull = (value) => {
    if (value === undefined || value === null || value === "") return null;
    const number = Number(value);
    return Number.isFinite(number) ? number : null;
  };

  const rawConn = String(item.connectionStatus || "").toUpperCase();
  const rawStatus = String(item.status || "").toUpperCase();
  const rawFlight = String(item.flightState || "").toUpperCase();
  const rawMission = String(item.missionStatus || item.mission || "").toUpperCase();

  const isOffline = rawConn === "OFFLINE" || rawStatus === "OFFLINE" || rawFlight === "OFFLINE";
  const connectionStatus = isOffline
    ? "OFFLINE"
    : (rawConn === "CONNECTED" || rawConn === "ONLINE" || item.status === "Online")
      ? "CONNECTED"
      : "NEVER_CONNECTED";

  const rawBat = toNumberOrNull(item.batteryPercent ?? item.battery);
  const battery = rawBat !== null ? roundNumber(rawBat, 1) : null;
  const isLowBattery = Boolean(item.lowBattery) || (battery !== null && battery <= 20) || rawFlight === "LOW_BATTERY";

  let displayStatus = "Never Connected";
  if (connectionStatus === "CONNECTED") {
    if (isLowBattery) {
      displayStatus = "Low Battery";
    } else if (rawMission === "IN_PROGRESS" || rawFlight === "IN_FLIGHT" || rawStatus === "IN FLIGHT" || rawStatus === "EN ROUTE") {
      displayStatus = "In Flight";
    } else if (rawMission === "RETURNING_TO_BASE" || rawFlight === "RETURNING_TO_BASE") {
      displayStatus = "Returning to Base";
    } else if (rawMission === "PAUSED" || rawFlight === "WAITING_FOR_RECOVERY") {
      displayStatus = "Paused";
    } else {
      displayStatus = "Online";
    }
  } else if (connectionStatus === "OFFLINE") {
    displayStatus = "Offline";
  }

  return {
    id: droneId,
    droneId,
    lat: toNumberOrNull(item.latitude ?? item.lat),
    lon: toNumberOrNull(item.longitude ?? item.lon),
    altitude: toNumberOrNull(item.altitude) !== null ? roundNumber(item.altitude, 1) : 0,
    battery,
    speed: toNumberOrNull(item.speedMetersPerSecond) !== null ? roundNumber(item.speedMetersPerSecond, 1) : 0,
    heading: toNumberOrNull(item.headingDegrees) !== null ? roundNumber(item.headingDegrees, 0) : 0,
    currentMission: item.currentMission || item.missionId || null,
    workflowId: item.workflowId || null,
    packageId: item.packageId || null,
    currentStep: item.currentStep || null,
    deliveryResult: item.deliveryResult || null,
    deliveredAt: item.deliveredAt || null,
    missionDestination: item.missionDestination || item.destination || null,
    missionProgressPercent: toNumberOrNull(item.missionProgressPercent) !== null ? roundNumber(item.missionProgressPercent, 1) : null,
    currentWaypoint: item.currentWaypoint || null,
    flightState: item.flightState || null,
    status: displayStatus,
    missionStatus: item.missionStatus || item.status || "IDLE",
    mission: item.missionStatus || item.status || "IDLE",
    connectionStatus,
    telemetrySource: item.telemetrySource || "NONE",
    timestamp: item.timestamp || null,
    lowBattery: isLowBattery,
    waypoints: item.waypoints,
    baseName: BASE_LOCATION.name,
  };
};

export function getInitialFleetDrones() {
  const list = [];
  const activeMissions = [
    {
      droneId: "DRONE-002",
      missionId: "auto-hitec-101",
      destination: "HITEC City Tech Hub",
      progress: 38.5,
      status: "In Flight",
      flightState: "IN_FLIGHT",
      speed: 21.4,
      heading: 300,
      lat: 17.4080,
      lon: 78.4420,
      destLat: 17.4435,
      destLon: 78.3772,
    },
    {
      droneId: "DRONE-004",
      missionId: "auto-banjara-102",
      destination: "Banjara Hills Medical Bay",
      progress: 62.0,
      status: "In Flight",
      flightState: "IN_FLIGHT",
      speed: 19.8,
      heading: 310,
      lat: 17.4020,
      lon: 78.4560,
      destLat: 17.4156,
      destLon: 78.4347,
    },
    {
      droneId: "DRONE-006",
      missionId: "auto-gachibowli-103",
      destination: "Gachibowli Logistics Center",
      progress: 45.0,
      status: "Returning to Base",
      flightState: "RETURNING_TO_BASE",
      speed: 20.6,
      heading: 120,
      lat: 17.4050,
      lon: 78.4350,
      destLat: 17.4401,
      destLon: 78.3489,
    },
    {
      droneId: "DRONE-008",
      missionId: "auto-secunderabad-104",
      destination: "Secunderabad Express Depot",
      progress: 22.0,
      status: "In Flight",
      flightState: "IN_FLIGHT",
      speed: 22.2,
      heading: 12,
      lat: 17.4120,
      lon: 78.4920,
      destLat: 17.4399,
      destLon: 78.4983,
    },
  ];
  const activeMap = new Map(activeMissions.map((m) => [m.droneId, m]));
  const offlineSet = new Set(["DRONE-014", "DRONE-028", "DRONE-042"]);
  const lowBatterySet = new Set(["DRONE-009", "DRONE-023"]);

  for (let i = 1; i <= 50; i++) {
    const droneId = `DRONE-${String(i).padStart(3, "0")}`;
    const active = activeMap.get(droneId);
    const isOffline = offlineSet.has(droneId);
    const isLowBattery = lowBatterySet.has(droneId);

    const row = Math.floor((i - 1) / 10);
    const col = (i - 1) % 10;
    const north = (row - 2) * 6.0;
    const east = (col - 4.5) * 6.0;
    const parkLat = BASE_LOCATION.latitude + north / 111320.0;
    const parkLon = BASE_LOCATION.longitude + east / (111320.0 * Math.cos((BASE_LOCATION.latitude * Math.PI) / 180.0));

    let battery = isLowBattery ? (droneId === "DRONE-009" ? 14.8 : 17.2) : 75 + ((i * 37) % 22);
    if (droneId === "DRONE-001") battery = 96.0;

    let displayStatus = "Online";
    let flightState = "IDLE";
    let missionStatus = "IDLE";
    let currentMission = null;
    let missionDestination = null;
    let missionProgressPercent = null;
    let lat = parkLat;
    let lon = parkLon;
    let altitude = 0;
    let speed = 0;
    let heading = 0;
    let currentWaypoint = null;
    let waypoints = null;

    if (isOffline) {
      displayStatus = "Offline";
      flightState = "OFFLINE";
    } else if (isLowBattery) {
      displayStatus = "Low Battery";
      flightState = "LOW_BATTERY";
    } else if (active) {
      displayStatus = active.status;
      flightState = active.flightState;
      missionStatus = active.status === "Returning to Base" ? "RETURNING_TO_BASE" : "IN_PROGRESS";
      currentMission = active.missionId;
      missionDestination = active.destination;
      missionProgressPercent = active.progress;
      lat = active.lat;
      lon = active.lon;
      altitude = 20;
      speed = active.speed;
      heading = active.heading;
      currentWaypoint = active.status === "Returning to Base" ? "HOME_BASE" : "DELIVERY_DESTINATION";
      waypoints = active.status === "Returning to Base"
        ? [{ name: "HOME_BASE", latitude: BASE_LOCATION.latitude, longitude: BASE_LOCATION.longitude, altitude: 0 }]
        : [{ name: active.destination, latitude: active.destLat, longitude: active.destLon, altitude: 20 }];
    }

    list.push({
      id: droneId,
      droneId,
      lat,
      lon,
      altitude,
      battery,
      speed,
      heading,
      currentMission,
      workflowId: currentMission ? `wf-${currentMission}` : null,
      packageId: currentMission ? `PKG-AUTO-${1000 + i * 37}` : null,
      currentStep: active ? (active.status === "Returning to Base" ? "RETURN_TO_BASE" : "EN_ROUTE") : null,
      deliveryResult: null,
      deliveredAt: null,
      missionDestination,
      missionProgressPercent,
      currentWaypoint,
      flightState,
      status: displayStatus,
      missionStatus,
      mission: missionStatus,
      connectionStatus: isOffline ? "OFFLINE" : "CONNECTED",
      telemetrySource: "SIMULATED",
      timestamp: new Date().toISOString(),
      lowBattery: isLowBattery,
      waypoints,
      baseName: BASE_LOCATION.name,
    });
  }
  return list;
}

export function getInitialMissions() {
  const now = Date.now();
  return [
    {
      missionId: "auto-hitec-101",
      droneId: "DRONE-002",
      destination: "HITEC City Tech Hub",
      status: "IN_PROGRESS",
      currentStep: "EN_ROUTE",
      packageId: "PKG-AUTO-4182",
      createdAt: new Date(now - 14000).toISOString(),
    },
    {
      missionId: "auto-banjara-102",
      droneId: "DRONE-004",
      destination: "Banjara Hills Medical Bay",
      status: "IN_PROGRESS",
      currentStep: "EN_ROUTE",
      packageId: "PKG-AUTO-7921",
      createdAt: new Date(now - 22000).toISOString(),
    },
    {
      missionId: "auto-gachibowli-103",
      droneId: "DRONE-006",
      destination: "Gachibowli Logistics Center",
      status: "RETURNING_TO_BASE",
      currentStep: "RETURN_TO_BASE",
      packageId: "PKG-AUTO-3349",
      createdAt: new Date(now - 28000).toISOString(),
    },
    {
      missionId: "auto-secunderabad-104",
      droneId: "DRONE-008",
      destination: "Secunderabad Express Depot",
      status: "IN_PROGRESS",
      currentStep: "EN_ROUTE",
      packageId: "PKG-AUTO-5510",
      createdAt: new Date(now - 8000).toISOString(),
    },
  ];
}

export function getInitialAlerts() {
  return [
    {
      id: "alert-init-101",
      type: "EMERGENCY_ABORT",
      severity: "danger",
      title: "Technical Abort - Motor Variance",
      message: "DRONE-007 detected Motor #2 RPM variance at 20m altitude. Automated emergency Safe Return-to-Base engaged.",
      droneId: "DRONE-007",
      missionId: "auto-secunderabad-104",
      timestamp: new Date(Date.now() - 45000).toISOString(),
      read: false,
    },
    {
      id: "alert-init-102",
      type: "LOW_BATTERY",
      severity: "warning",
      title: "Battery Warning Threshold",
      message: "DRONE-009 battery reached 14.8% (threshold 20%). Ground crew battery swap recommended.",
      droneId: "DRONE-009",
      timestamp: new Date(Date.now() - 120000).toISOString(),
      read: false,
    },
  ];
}

const FleetContext = createContext(null);

export function useFleet() {
  const value = useContext(FleetContext);
  if (!value) throw new Error("useFleet must be used inside <FleetDataProvider>");
  return value;
}

export function FleetDataProvider({ children }) {
  const [drones, setDrones] = useState(getInitialFleetDrones);
  const [selectedId, setSelectedId] = useState("DRONE-001");
  const [search, setSearch] = useState("");
  const [filter, setFilter] = useState("All");
  const [apiError, setApiError] = useState("");
  const [webSocketStatus, setWebSocketStatus] = useState("Connecting...");
  const [webSocketLive, setWebSocketLive] = useState(false);
  const [loading, setLoading] = useState(false);

  const [missions, setMissions] = useState(getInitialMissions);
  const [missionsLoaded, setMissionsLoaded] = useState(true);
  const [missionSearch, setMissionSearch] = useState("");
  const [missionStatusFilter, setMissionStatusFilter] = useState("All");
  const [missionBusy, setMissionBusy] = useState(false);
  const [missionNotice, setMissionNotice] = useState("");
  const [missionDetails, setMissionDetails] = useState(null);

  const [alerts, setAlerts] = useState(getInitialAlerts);
  const [alertsLoaded, setAlertsLoaded] = useState(true);

  const [simulationStatus, setSimulationStatus] = useState(null);
  const [simulationBusy, setSimulationBusy] = useState(false);
  const [simulationNotice, setSimulationNotice] = useState("");

  const missionFetchSequenceRef = useRef(0);

  /* ----------------------------- alerts ----------------------------- */
  const fetchAlerts = useCallback(async () => {
    try {
      const response = await apiFetch("/api/alerts");
      if (response.ok) {
        const payload = await response.json();
        if (Array.isArray(payload)) {
          setAlerts(payload);
          setAlertsLoaded(true);
        }
      }
    } catch {
      // Background retry
    }
  }, []);

  const markAlertAsRead = async (id) => {
    try {
      await apiFetch(`/api/alerts/${encodeURIComponent(id)}/read`, { method: "PUT" });
      setAlerts((current) =>
        current.map((alert) => (alert.id === id ? { ...alert, read: true } : alert))
      );
    } catch (err) {
      console.error("Mark alert read failed:", err);
    }
  };

  const markAllAlertsAsRead = async () => {
    try {
      await apiFetch("/api/alerts/read-all", { method: "PUT" });
      setAlerts((current) => current.map((alert) => ({ ...alert, read: true })));
    } catch (err) {
      console.error("Mark all alerts read failed:", err);
    }
  };

  useEffect(() => {
    const initialId = window.setTimeout(fetchAlerts, 0);
    const interval = window.setInterval(fetchAlerts, 10000);
    return () => {
      window.clearTimeout(initialId);
      window.clearInterval(interval);
    };
  }, [fetchAlerts]);

  /* ----------------------------- missions ----------------------------- */
  const fetchMissions = useCallback(async () => {
    const requestSequence = ++missionFetchSequenceRef.current;

    try {
      // Fetch full mission list so all tabs (All, Active, Completed, Failed, Cancelled)
      // and KPI metrics have full, accurate data at all times.
      const response = await apiFetch("/api/missions");
      if (!response.ok) {
        throw new Error("Mission list failed (" + response.status + ")");
      }
      const payload = await response.json();
      if (requestSequence === missionFetchSequenceRef.current) {
        setMissions(sortMissionsNewestFirst(Array.isArray(payload) ? payload : []));
        setMissionsLoaded(true);
      }
    } catch (error) {
      if (requestSequence === missionFetchSequenceRef.current) {
        console.error("Mission fetch failed:", error);
        setMissionNotice("Unable to refresh missions. Check the backend connection.");
        setMissionsLoaded(true);
      }
    }
  }, []);

  /** Submits mission creation with optional droneId, destination, and packageId */
  const createMission = async ({ droneId, destination, packageId }) => {
    const target = (destination || "").trim();

    if (!target) {
      setMissionNotice("Enter a delivery destination.");
      return false;
    }

    const isAuto = !droneId || droneId === "AUTO";
    const targetDrone = isAuto ? undefined : droneId;

    setMissionBusy(true);
    setMissionNotice("");

    try {
      const payload = { destination: target };
      if (targetDrone) payload.droneId = targetDrone;
      if (packageId && packageId.trim()) payload.packageId = packageId.trim();

      const response = await apiFetch("/api/missions", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });

      if (!response.ok) {
        const errPayload = await response.json().catch(() => ({}));
        throw new Error(errPayload.message || errPayload.error || `Create failed (${response.status})`);
      }

      const created = await response.json();
      setMissionNotice(
        `Mission created successfully! ID: ${created.missionId} | Drone: ${created.droneId} | Package: ${created.packageId || "Assigned"}`
      );
      await fetchMissions();
      await fetchAlerts();
      return created;
    } catch (error) {
      setMissionNotice(error.message || "Mission creation failed.");
      return false;
    } finally {
      setMissionBusy(false);
    }
  };

  /** Actions: details, storm, cancel, return-to-base, abort. */
  const runMissionAction = async (mission, action) => {
    if (!mission?.missionId) return;

    setMissionBusy(true);
    setMissionNotice("");

    try {
      const missionUrl = "/api/missions/" + encodeURIComponent(mission.missionId);

      if (action === "details") {
        setMissionDetails({ mission, workflowState: null, loading: true });

        const [detailsResponse, workflowResponse] = await Promise.all([
          apiFetch(missionUrl),
          apiFetch(missionUrl + "/workflow-state"),
        ]);

        const payload = detailsResponse.ok ? await detailsResponse.json().catch(() => mission) : mission;
        const workflowState = workflowResponse.ok ? await workflowResponse.json().catch(() => null) : null;

        setMissionDetails({ mission: payload || mission, workflowState, loading: false });
        await fetchMissions();
        return;
      }

      const actionUrl = action === "storm"
        ? missionUrl + "/storm?testMode=true"
        : missionUrl + (
            action === "cancel"
              ? "/cancel"
              : action === "return"
                ? "/return-to-base"
                : "/abort");
      const response = await apiFetch(actionUrl, { method: "PUT" });

      if (!response.ok) {
        const payload = await response.json().catch(() => ({}));
        throw new Error(payload.message || payload.error || action + " failed (" + response.status + ")");
      }

      const actionMessage = {
        storm: "Storm test initiated for drone.",
        abort: "Emergency abort signal sent.",
        cancel: "Mission cancellation requested.",
        return: "Return-to-base signal sent.",
      };
      setMissionNotice(actionMessage[action]);
      await fetchMissions();
      await fetchAlerts();
    } catch (error) {
      setMissionNotice(error.message || "Mission action failed.");
    } finally {
      setMissionBusy(false);
    }
  };

  useEffect(() => {
    let stopped = false;
    let timeoutId;

    const refreshMissions = async () => {
      await fetchMissions();
      if (!stopped) timeoutId = window.setTimeout(refreshMissions, 5000);
    };

    refreshMissions();
    return () => {
      stopped = true;
      window.clearTimeout(timeoutId);
    };
  }, [fetchMissions]);

  /* ------------------------------ drones ------------------------------ */
  useEffect(() => {
    let stopped = false;
    let timeoutId;

    const loadDrones = async () => {
      try {
        const response = await apiFetch("/api/drones");
        if (!response.ok) {
          throw new Error("Failed to load fleet (" + response.status + ")");
        }

        const payload = await response.json();
        const nextDrones = Array.isArray(payload)
          ? payload.map(normalizeDrone)
          : [];
        if (stopped) return;

        setApiError("");
        setDrones((current) => {
          const currentById = new Map(
            current.map((drone) => [drone.id, drone])
          );
          return nextDrones.map((restDrone) => {
            const liveDrone = currentById.get(restDrone.id);
            const liveTimestamp = Date.parse(liveDrone?.timestamp || "");
            const restTimestamp = Date.parse(restDrone.timestamp || "");
            if (
              !liveDrone ||
              !Number.isFinite(liveTimestamp) ||
              !Number.isFinite(restTimestamp) ||
              liveTimestamp <= restTimestamp
            ) {
              return restDrone;
            }
            const missionStatus =
              liveDrone.missionStatus || restDrone.missionStatus;
            const currentMission =
              liveDrone.currentMission || restDrone.currentMission;
            const missionChanged = Boolean(
              liveDrone.currentMission
              && liveDrone.currentMission !== restDrone.currentMission
            );
            const connectionStatus =
              liveDrone.connectionStatus || restDrone.connectionStatus;
            const waypoints = missionStatus === "RETURNING_TO_BASE"
              ? [{
                  name: "HOME_BASE",
                  latitude: BASE_LOCATION.latitude,
                  longitude: BASE_LOCATION.longitude,
                  altitude: 0,
                }]
              : ["COMPLETED", "FAILED", "ABORTED", "CANCELLED"]
                  .includes(String(missionStatus).toUpperCase())
                || missionChanged
                ? []
                : liveDrone.waypoints || restDrone.waypoints;
            return normalizeDrone({
              ...restDrone,
              latitude: liveDrone.lat,
              longitude: liveDrone.lon,
              altitude: liveDrone.altitude,
              batteryPercent: liveDrone.battery,
              speedMetersPerSecond: liveDrone.speed,
              headingDegrees: liveDrone.heading,
              missionId: currentMission,
              currentMission,
              missionProgressPercent: missionChanged
                ? 0
                : liveDrone.missionProgressPercent
                  ?? restDrone.missionProgressPercent,
              currentWaypoint: missionChanged
                ? null
                : liveDrone.currentWaypoint || restDrone.currentWaypoint,
              flightState: missionChanged
                ? getFlightState(
                    missionStatus, connectionStatus, liveDrone.lowBattery)
                : liveDrone.flightState || restDrone.flightState,
              waypoints,
              missionStatus,
              status: liveDrone.status,
              connectionStatus,
              telemetrySource: liveDrone.telemetrySource,
              timestamp: liveDrone.timestamp,
              lowBattery: liveDrone.lowBattery,
            });
          });
        });
      } catch (error) {
        console.error("Fleet fetch failed:", error);
        if (!stopped) {
          setApiError("Live fleet data unavailable. Reconnect to the backend to load drone data.");
        }
      } finally {
        if (!stopped) setLoading(false);
      }
    };

    loadDrones();
    timeoutId = window.setInterval(loadDrones, 4000);
    return () => {
      stopped = true;
      window.clearInterval(timeoutId);
    };
  }, []);

  /* ---------------------------- simulation ---------------------------- */
  const refreshSimulationStatus = useCallback(async () => {
    try {
      const response = await apiFetch("/api/simulation/status");
      if (!response.ok) {
        const payload = await response.json().catch(() => ({}));
        throw new Error(payload.message || `Simulation status failed (${response.status})`);
      }
      const payload = await response.json();
      setSimulationStatus(payload);
    } catch (error) {
      setSimulationNotice(error.message || "Simulation status unavailable.");
    }
  }, []);

  useEffect(() => {
    const initialRefreshId = window.setTimeout(refreshSimulationStatus, 0);
    const intervalId = window.setInterval(refreshSimulationStatus, 5000);
    return () => {
      window.clearTimeout(initialRefreshId);
      window.clearInterval(intervalId);
    };
  }, [refreshSimulationStatus]);

  const toggleSimulation = async () => {
    setSimulationBusy(true);
    setSimulationNotice("");
    try {
      const action = simulationStatus?.enabled ? "stop" : "start";
      const response = await apiFetch(`/api/simulation/${action}`, {
        method: "POST",
      });
      if (!response.ok) {
        const payload = await response.json().catch(() => ({}));
        throw new Error(payload.message || `Simulation ${action} failed (${response.status})`);
      }
      const payload = await response.json();
      setSimulationStatus(payload);
      setSimulationNotice(
        payload.enabled
          ? "Simulated telemetry started."
          : "Simulated telemetry stopped."
      );
    } catch (error) {
      setSimulationNotice(error.message || "Unable to change simulation state.");
    } finally {
      setSimulationBusy(false);
    }
  };

  /* ------------------------ STOMP / SockJS live feed ------------------------ */
  useEffect(() => {
    const client = new Client({
      webSocketFactory: () => new SockJS("/ws"),
      connectHeaders: {},
      reconnectDelay: 5000,
      heartbeatIncoming: 4000,
      heartbeatOutgoing: 4000,
      onConnect: () => {
        setWebSocketStatus("Live telemetry connected");
        setWebSocketLive(true);

        client.subscribe("/topic/TELEMETRY_UPDATE", (message) => {
          try {
            const payload = JSON.parse(message.body);
            const liveTelemetry = normalizeDrone(payload.data || payload);

            setDrones((current) => {
              const hasDrone = current.some((item) => item.id === liveTelemetry.id);
              if (hasDrone) {
                return current.map((item) =>
                  item.id === liveTelemetry.id
                    ? {
                        ...item,
                        ...liveTelemetry,
                        waypoints: (Array.isArray(liveTelemetry.waypoints) && liveTelemetry.waypoints.length > 0)
                          ? liveTelemetry.waypoints
                          : item.waypoints,
                        currentMission: liveTelemetry.currentMission || item.currentMission,
                        missionDestination: liveTelemetry.missionDestination || item.missionDestination,
                        missionStatus: liveTelemetry.missionStatus || item.missionStatus,
                        mission: liveTelemetry.missionStatus || item.mission,
                      }
                    : item
                );
              }

              return [...current, liveTelemetry];
            });

          } catch (error) {
            console.error("Telemetry message parse failed:", error);
          }
        });

        client.subscribe("/topic/MISSION_STATUS_UPDATE", (message) => {
          try {
            const payload = JSON.parse(message.body);
            const missionUpdate = payload.data || payload;
            const droneId = missionUpdate.droneId;
            if (missionUpdate.missionId) {
              setMissions((current) => {
                const exists = current.some(
                  (item) => item.missionId === missionUpdate.missionId
                );

                const nextList = exists
                  ? current.map((item) =>
                      item.missionId === missionUpdate.missionId
                        ? { ...item, ...missionUpdate }
                        : item
                    )
                  : [missionUpdate, ...current];

                return sortMissionsNewestFirst(nextList);
              });
            }

            if (!droneId) return;

            setDrones((current) =>
              current.map((item) => {
                if (item.id !== droneId) return item;

                const missionId = missionUpdate.missionId || item.currentMission;
                const missionChanged = Boolean(
                  missionUpdate.missionId
                  && missionUpdate.missionId !== item.currentMission
                );
                const missionStatus =
                  missionUpdate.status || item.missionStatus;
                const waypoints = missionStatus === "RETURNING_TO_BASE"
                  ? [{
                      name: "HOME_BASE",
                      latitude: BASE_LOCATION.latitude,
                      longitude: BASE_LOCATION.longitude,
                      altitude: 0,
                    }]
                  : ["COMPLETED", "FAILED", "ABORTED", "CANCELLED"]
                      .includes(String(missionStatus).toUpperCase())
                    || missionChanged
                    ? []
                    : item.waypoints;
                const nextItem = {
                  ...item,
                  missionStatus,
                  mission: missionStatus,
                  connectionStatus: item.connectionStatus,
                  currentMission: missionId,
                  currentStep: missionUpdate.currentStep || item.currentStep,
                  packageId: missionUpdate.packageId || item.packageId,
                  deliveryResult: missionUpdate.deliveryResult || item.deliveryResult,
                  deliveredAt: missionUpdate.deliveredAt || item.deliveredAt,
                  missionDestination:
                    missionUpdate.destination || item.missionDestination,
                  missionProgressPercent: missionChanged
                    ? 0 : item.missionProgressPercent,
                  currentWaypoint: missionChanged
                    ? null : item.currentWaypoint,
                  flightState: getFlightState(
                    missionStatus,
                    item.connectionStatus,
                    item.lowBattery
                  ),
                  waypoints,
                };

                return normalizeDrone(nextItem);
              })
            );
          } catch (error) {
            console.error("Mission message parse failed:", error);
          }
        });

        // Real Alerts topic
        client.subscribe("/topic/ALERTS", (message) => {
          try {
            const payload = JSON.parse(message.body);
            const alertData = payload.data || payload;
            if (alertData && alertData.id) {
              setAlerts((current) => {
                const exists = current.some((a) => a.id === alertData.id);
                return exists
                  ? current.map((a) => (a.id === alertData.id ? { ...a, ...alertData } : a))
                  : [alertData, ...current];
              });
            }
          } catch (error) {
            console.error("Alert message parse failed:", error);
          }
        });
      },
      onDisconnect: () => {
        setWebSocketStatus("WebSocket disconnected. Reconnecting...");
        setWebSocketLive(false);
      },
      onWebSocketClose: () => {
        setWebSocketStatus("WebSocket disconnected. Reconnecting...");
        setWebSocketLive(false);
      },
    });

    client.activate();
    return () => {
      client.deactivate();
    };
  }, []);

  const selectedDrone =
    drones.find((drone) => drone.id === selectedId) || drones[0] || null;

  /* ---------------------- Real KPI stats without fake fallbacks ---------------------- */
  const stats = useMemo(() => {
    const total = drones.length;
    const isOffline = (d) =>
      d.connectionStatus === "OFFLINE" ||
      d.status === "Offline" ||
      d.flightState === "OFFLINE";
    const offlineCount = drones.filter(isOffline).length;
    const isOnline = (d) => !isOffline(d);
    const onlineCount = drones.filter(isOnline).length;
    const lowBatCount = drones.filter(
      (d) => d.lowBattery || (d.battery !== null && d.battery !== undefined && d.battery <= 20) || d.flightState === "LOW_BATTERY"
    ).length;
    const activeCount = missions.filter(
      (m) => ACTIVE_STATUSES.includes(String(m.status || "").toUpperCase())
    ).length || drones.filter(
      (d) => ACTIVE_STATUSES.includes(String(d.missionStatus || "").toUpperCase()) || d.status === "In Flight" || d.status === "Returning to Base"
    ).length;

    return {
      total,
      online: onlineCount,
      offline: offlineCount,
      lowBattery: lowBatCount,
      activeMissions: activeCount,
    };
  }, [drones, missions]);

  const telemetrySourceLabel = useMemo(() => {
    const simulated = drones.some((d) => d.telemetrySource === "SIMULATED");
    const hardware = drones.some((d) => d.telemetrySource === "HARDWARE");
    const unspecified = drones.some(
      (d) => d.telemetrySource !== "NONE"
        && d.telemetrySource !== "SIMULATED"
        && d.telemetrySource !== "HARDWARE"
    );
    if (simulated && hardware) return "MIXED TELEMETRY SOURCES";
    if (simulated) return "SIMULATED TELEMETRY";
    if (hardware) return "HARDWARE-REPORTED TELEMETRY";
    if (unspecified) return "UNSPECIFIED TELEMETRY SOURCE";
    return "NO TELEMETRY";
  }, [drones]);

  /* ------------------- Enhanced search & filter matching ------------------- */
  const filteredDrones = useMemo(() => {
    const q = search.trim().toLowerCase();
    const normalizedQ = q.replace(/[\s-_]+/g, "");

    const isOffline = (d) =>
      d.connectionStatus === "OFFLINE" ||
      d.status === "Offline" ||
      d.flightState === "OFFLINE";

    return drones.filter((drone) => {
      let matchesSearch = true;
      if (q) {
        const id = String(drone.id || "").toLowerCase();
        const shortId = formatShortId(drone.id).toLowerCase();
        const status = String(drone.status || "").toLowerCase();
        const flightState = String(drone.flightState || "").toLowerCase();
        const mission = String(drone.currentMission || drone.missionId || "").toLowerCase();
        const dest = String(drone.missionDestination || drone.destination || "").toLowerCase();
        const pkg = String(drone.packageId || "").toLowerCase();

        const normalizedId = id.replace(/[\s-_]+/g, "");
        const normalizedShortId = shortId.replace(/[\s-_]+/g, "");

        matchesSearch =
          id.includes(q) ||
          shortId.includes(q) ||
          normalizedId.includes(normalizedQ) ||
          normalizedShortId.includes(normalizedQ) ||
          status.includes(q) ||
          flightState.includes(q) ||
          mission.includes(q) ||
          dest.includes(q) ||
          pkg.includes(q);
      }

      let matchesFilter = true;
      if (filter === "Online") {
        matchesFilter = !isOffline(drone);
      } else if (filter === "In Flight") {
        matchesFilter =
          drone.status === "In Flight" ||
          drone.status === "Returning to Base" ||
          drone.flightState === "IN_FLIGHT" ||
          drone.flightState === "RETURNING_TO_BASE" ||
          ACTIVE_STATUSES.includes(String(drone.missionStatus || "").toUpperCase());
      } else if (filter === "Offline") {
        matchesFilter = isOffline(drone);
      } else if (filter === "Low Battery") {
        matchesFilter = drone.lowBattery || (drone.battery !== null && drone.battery <= 20) || drone.flightState === "LOW_BATTERY";
      }

      return matchesSearch && matchesFilter;
    });
  }, [drones, search, filter]);

  const unreadAlertCount = useMemo(() => {
    return alerts.filter((a) => !a.read).length;
  }, [alerts]);

  const value = {
    drones,
    selectedId,
    setSelectedId,
    selectedDrone,
    selectDrone: (drone) => setSelectedId(drone.id),
    search,
    setSearch,
    filter,
    setFilter,
    filteredDrones,
    stats,
    telemetrySourceLabel,
    apiError,
    loading,
    webSocketStatus,
    webSocketLive,
    alerts,
    alertsLoaded,
    alertCount: unreadAlertCount,
    markAlertAsRead,
    markAllAlertsAsRead,

    missions,
    missionsLoaded,
    missionSearch,
    setMissionSearch,
    missionStatusFilter,
    setMissionStatusFilter,
    missionBusy,
    missionNotice,
    setMissionNotice,
    missionDetails,
    setMissionDetails,
    fetchMissions,
    createMission,
    runMissionAction,

    simulationStatus,
    simulationBusy,
    simulationNotice,
    setSimulationNotice,
    toggleSimulation,
  };

  return <FleetContext.Provider value={value}>{children}</FleetContext.Provider>;
}
