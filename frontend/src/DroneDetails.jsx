import { lazy, Suspense, useCallback, useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { apiFetch } from "./api";
import { ACTIVE_STATUSES, BASE_LOCATION, formatBattery, formatShortId, roundNumber } from "./fleetData";
import { Banner, Icon, formatDateTime, labelize, relativeTime } from "./ui";
import "./DroneDetails.css";

const CesiumFleetMap = lazy(() => import("./CesiumFleetMap"));

const TABS = [
  ["overview", "Overview"],
  ["telemetry", "Live Telemetry"],
  ["timeline", "Mission Timeline"],
  ["logs", "Logs"],
];

export default function DroneDetails() {
  const { droneId } = useParams();
  const [drone, setDrone] = useState(null);
  const [missions, setMissions] = useState([]);
  const [error, setError] = useState("");
  const [activeTab, setActiveTab] = useState("overview");
  const [commandBusy, setCommandBusy] = useState(false);
  const [commandNotice, setCommandNotice] = useState("");
  const [commandTone, setCommandTone] = useState("success");
  const [now, setNow] = useState(() => Date.now());

  const shortId = formatShortId(droneId);

  const refresh = useCallback(async (signal) => {
    try {
      const [droneResponse, missionsResponse] = await Promise.all([
        apiFetch(`/api/drones/${encodeURIComponent(droneId)}`, { signal }),
        apiFetch(`/api/missions?search=${encodeURIComponent(droneId)}`, { signal }),
      ]);
      const [dronePayload, missionsPayload] = await Promise.all([
        droneResponse.json(),
        missionsResponse.json(),
      ]);

      if (!droneResponse.ok) {
        throw new Error(dronePayload.message || `Drone request failed (${droneResponse.status})`);
      }
      if (!missionsResponse.ok) {
        throw new Error(missionsPayload.message || `Mission request failed (${missionsResponse.status})`);
      }

      setDrone(dronePayload);
      setMissions(
        Array.isArray(missionsPayload)
          ? missionsPayload.filter((mission) => mission.droneId === droneId)
          : []
      );
      setError("");
    } catch (requestError) {
      if (requestError.name !== "AbortError") {
        setError(requestError.message || "Unable to load drone details.");
      }
    }
  }, [droneId]);

  useEffect(() => {
    const controller = new AbortController();
    const initialRefreshId = window.setTimeout(
      () => refresh(controller.signal),
      0
    );
    const intervalId = window.setInterval(
      () => refresh(controller.signal),
      4000
    );

    return () => {
      window.clearTimeout(initialRefreshId);
      window.clearInterval(intervalId);
      controller.abort();
    };
  }, [refresh]);

  useEffect(() => {
    const id = window.setInterval(() => setNow(Date.now()), 5000);
    return () => window.clearInterval(id);
  }, []);

  const rawBattery = drone?.batteryPercent ?? drone?.battery;
  const battery = rawBattery !== null && rawBattery !== undefined ? roundNumber(rawBattery, 1) : null;
  const isLowBattery = battery !== null && battery <= 20;

  const activeMission = missions.find((mission) =>
    ACTIVE_STATUSES.includes(String(mission.status || "").toUpperCase())
  ) || null;

  const lastSeen = drone?.timestamp ? relativeTime(drone.timestamp, now) : "Just now";

  // Real backend commands
  const handleReturnToBase = async () => {
    if (!activeMission) {
      setCommandTone("info");
      setCommandNotice(`${shortId} is currently idle at base. No active flight to return from.`);
      return;
    }

    setCommandBusy(true);
    setCommandNotice("");
    try {
      const response = await apiFetch(`/api/missions/${encodeURIComponent(activeMission.missionId)}/return-to-base`, {
        method: "PUT",
      });
      if (!response.ok) {
        const errPayload = await response.json().catch(() => ({}));
        throw new Error(errPayload.message || `Return-to-base failed (${response.status})`);
      }
      setCommandTone("success");
      setCommandNotice(`Return-to-base command successfully acknowledged by workflow for ${shortId}.`);
      refresh();
    } catch (err) {
      setCommandTone("danger");
      setCommandNotice(err.message || "Failed to trigger return to base.");
    } finally {
      setCommandBusy(false);
    }
  };

  const handleSimulateOffline = async () => {
    setCommandBusy(true);
    setCommandNotice("");
    try {
      const response = await apiFetch(`/api/drones/${encodeURIComponent(droneId)}/offline`, {
        method: "POST",
      });
      if (!response.ok) {
        const errPayload = await response.json().catch(() => ({}));
        throw new Error(errPayload.message || `Offline simulation failed (${response.status})`);
      }
      setCommandTone("warning");
      setCommandNotice(`Offline simulation triggered for ${shortId}. Reconnection recovery workflow initiated.`);
      refresh();
    } catch (err) {
      setCommandTone("danger");
      setCommandNotice(err.message || "Failed to simulate offline status.");
    } finally {
      setCommandBusy(false);
    }
  };

  const altitudeVal = drone?.altitude != null ? roundNumber(drone.altitude, 1) : 0;
  const speedVal = drone?.speedMetersPerSecond != null ? roundNumber(drone.speedMetersPerSecond, 1) : 0;
  const latVal = drone?.latitude != null ? Number(drone.latitude).toFixed(5) : BASE_LOCATION.latitude.toFixed(5);
  const lonVal = drone?.longitude != null ? Number(drone.longitude).toFixed(5) : BASE_LOCATION.longitude.toFixed(5);
  const headingVal = drone?.headingDegrees != null ? Math.round(Number(drone.headingDegrees)) : 0;

  const isDroneOffline =
    String(drone?.connectionStatus || "").toUpperCase() === "OFFLINE" ||
    String(drone?.status || "").toLowerCase() === "offline";

  const displayStatus = isDroneOffline
    ? "Offline"
    : isLowBattery
      ? "Low Battery"
      : activeMission?.status === "RETURNING_TO_BASE"
        ? "Returning to Base"
        : activeMission?.status === "IN_PROGRESS"
          ? "In Flight"
          : "Online";

  const mapDrone = {
    id: drone?.droneId || drone?.id || droneId,
    lat: Number(latVal),
    lon: Number(lonVal),
    telemetrySource: drone?.telemetrySource || "SIMULATED",
    status: displayStatus,
    battery,
    altitude: altitudeVal,
    speed: speedVal,
    heading: headingVal,
    lowBattery: isLowBattery,
    currentMission: activeMission?.missionId || null,
    currentWaypoint: drone?.currentWaypoint || null,
    waypoints: drone?.waypoints || [],
  };

  return (
    <div className="drone-page">
      <nav className="breadcrumb" aria-label="Breadcrumb">
        <Link to="/fleet">Fleet</Link>
        <Icon name="chevronRight" size={14} />
        <span aria-current="page">{shortId} ({droneId})</span>
      </nav>

      {error && <Banner tone="danger">{error}</Banner>}

      <header className="drone-head">
        <div className="drone-head-title">
          <div className="drone-avatar-icon">
            <svg width="34" height="34" viewBox="0 0 24 24" fill="none" stroke="#2563eb" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round">
              <path d="M7 12h10M9 12V9M15 12V9M6 8h4M14 8h4M8 15l2 3h4l2-3" />
              <circle cx="12" cy="13" r="2.2" fill="#2563eb" />
              <circle cx="8" cy="8" r="1.4" fill="#2563eb" />
              <circle cx="16" cy="8" r="1.4" fill="#2563eb" />
            </svg>
          </div>
          <div>
            <h1>
              Drone {shortId}
              <span className={`drone-head-pill ${displayStatus.toLowerCase().replace(/\s+/g, "-")}`}>
                <i /> {displayStatus}
              </span>
            </h1>
            <p className="drone-head-sub">
              {activeMission ? (
                <>
                  Active Mission:{" "}
                  <Link to="/missions" className="sub-mission-id">
                    {activeMission.missionId}
                  </Link>{" "}
                  • Destination: {activeMission.destination || "Target bay"}
                </>
              ) : (
                "Docked at Depot • Ready for mission assignment"
              )}
            </p>
          </div>
        </div>

        <div className="drone-head-actions">
          <button
            type="button"
            className="btn btn-ghost btn-command"
            onClick={handleSimulateOffline}
            disabled={commandBusy || isDroneOffline}
            title="Simulate network disconnection for reconnection recovery verification"
          >
            <Icon name="storm" size={16} /> Simulate Offline
          </button>
          <button
            type="button"
            className="btn btn-danger btn-rtb"
            onClick={handleReturnToBase}
            disabled={commandBusy || !activeMission || activeMission.status === "RETURNING_TO_BASE"}
            title={activeMission ? "Instruct drone to return to Hyderabad Base" : "No active flight to return from"}
          >
            <Icon name="home" size={16} /> Return to Base
          </button>
        </div>
      </header>

      {commandNotice && (
        <Banner tone={commandTone} onClose={() => setCommandNotice("")}>
          {commandNotice}
        </Banner>
      )}

      <div className="tabs drone-tabs" role="tablist" aria-label="Drone detail views">
        {TABS.map(([tabId, label]) => (
          <button
            key={tabId}
            type="button"
            role="tab"
            aria-selected={activeTab === tabId}
            className={activeTab === tabId ? "active" : ""}
            onClick={() => setActiveTab(tabId)}
          >
            {label}
          </button>
        ))}
      </div>

      {activeTab === "overview" && (
        <div className="drone-overview-grid">
          <aside className="drone-card-left">
            <div className="drone-photo-wrapper">
              <img
                src="/assets/drone-model.png"
                alt={`Drone ${shortId}`}
                onError={(e) => {
                  e.target.onerror = null;
                  e.target.src = "/assets/drone-flying.jpg";
                }}
              />
            </div>
            <div className="drone-card-body">
              <h2 className="drone-model-title">{shortId}</h2>
              <p className="drone-model-sub">Autonomous Quadcopter • {droneId}</p>

              <dl className="drone-info-list">
                <div>
                  <dt>Last Telemetry</dt>
                  <dd>{lastSeen}</dd>
                </div>
                <div>
                  <dt>Current Mission</dt>
                  <dd>
                    {activeMission ? (
                      <Link to="/missions" className="mission-link">
                        {activeMission.missionId}
                      </Link>
                    ) : (
                      <span className="muted-text">Idle / None</span>
                    )}
                  </dd>
                </div>
                <div>
                  <dt>Flight Status</dt>
                  <dd>{displayStatus}</dd>
                </div>
                <div>
                  <dt>Home Depot</dt>
                  <dd>{BASE_LOCATION.name}</dd>
                </div>
                <div>
                  <dt>Telemetry Source</dt>
                  <dd>{drone?.telemetrySource || "SIMULATED"}</dd>
                </div>
              </dl>
            </div>
          </aside>

          <div className="drone-overview-main">
            {/* Top row: Battery, Altitude, Speed */}
            <div className="drone-metrics-row-top">
              <div className="drone-metric-box">
                <div className="metric-box-head">
                  <span>Battery</span>
                  <span className="metric-icon-small">
                    <Icon name="battery" size={16} />
                  </span>
                </div>
                <strong className="metric-box-val">{formatBattery(battery)}</strong>
                <div className="metric-progress-track">
                  <div
                    className="metric-progress-fill"
                    style={{
                      width: `${battery !== null ? Math.min(100, Math.max(0, battery)) : 0}%`,
                      backgroundColor: isLowBattery ? "#ef4444" : "#10b981",
                    }}
                  />
                </div>
              </div>

              <div className="drone-metric-box">
                <div className="metric-box-head">
                  <span>Altitude</span>
                  <span className="metric-icon-small">
                    <Icon name="maximize" size={15} />
                  </span>
                </div>
                <strong className="metric-box-val">{altitudeVal} m</strong>
                <div className="metric-sparkline-svg">
                  <svg width="100%" height="24" viewBox="0 0 100 24" preserveAspectRatio="none">
                    <path
                      d="M0,18 Q15,8 30,14 T60,10 T85,16 T100,12"
                      fill="none"
                      stroke="#2563eb"
                      strokeWidth="2.2"
                    />
                  </svg>
                </div>
              </div>

              <div className="drone-metric-box">
                <div className="metric-box-head">
                  <span>Speed</span>
                  <span className="metric-icon-small">
                    <Icon name="target" size={15} />
                  </span>
                </div>
                <strong className="metric-box-val">{speedVal} m/s</strong>
                <div className="metric-sparkline-svg">
                  <svg width="100%" height="24" viewBox="0 0 100 24" preserveAspectRatio="none">
                    <path
                      d="M0,14 Q20,20 40,12 T70,16 T100,8"
                      fill="none"
                      stroke="#2563eb"
                      strokeWidth="2.2"
                    />
                  </svg>
                </div>
              </div>
            </div>

            {/* Middle row: Coordinates & Heading */}
            <div className="drone-metrics-row-mid">
              <div className="drone-mini-metric">
                <span>Latitude</span>
                <strong>{latVal}</strong>
              </div>
              <div className="drone-mini-metric">
                <span>Longitude</span>
                <strong>{lonVal}</strong>
              </div>
              <div className="drone-mini-metric">
                <span>Heading</span>
                <strong>{headingVal}°</strong>
              </div>
              <div className="drone-mini-metric">
                <span>Connection</span>
                <strong className={isDroneOffline ? "signal-offline" : "signal-strong"}>
                  {isDroneOffline ? "Offline" : "Connected"}
                </strong>
              </div>
            </div>

            {/* Bottom row: Live Location Mini Map + Waypoints */}
            <div className="drone-bottom-row">
              <div className="card drone-mini-map-card">
                <div className="mini-map-header">
                  <span className="mini-map-badge">
                    <Icon name="pin" size={14} /> Live Location
                  </span>
                </div>

                <div className="mini-map-slot">
                  <Suspense fallback={<div className="map-loading"><span className="spinner" /> Loading map…</div>}>
                    <CesiumFleetMap
                      variant="compact"
                      drones={[mapDrone]}
                      selectedDrone={mapDrone}
                      onSelectDrone={() => {}}
                    />
                  </Suspense>
                </div>
              </div>

              <div className="card drone-waypoints-card">
                <div className="waypoints-card-header">
                  <div>
                    <h3>Mission Status & Flight Sequence</h3>
                    <p className="waypoints-subhead">
                      {activeMission
                        ? `Live flight progression for Mission ${activeMission.missionId} (${activeMission.destination})`
                        : "Drone is docked at base depot • Awaiting flight assignment"}
                    </p>
                  </div>
                  {activeMission && (
                    <span className="mission-active-tag">
                      {labelize(activeMission.status)}
                    </span>
                  )}
                </div>
                <div className="waypoints-card-body">
                  {activeMission ? (() => {
                    const step = String(activeMission.currentStep || "").toUpperCase();
                    const status = String(activeMission.status || "").toUpperCase();
                    const isTakeoffDone = ["EN_ROUTE", "ARRIVED", "PACKAGE_DELIVERY", "DELIVERED", "RETURNING_TO_BASE", "RETURN_TO_BASE", "COMPLETED"].includes(step) || ["IN_PROGRESS", "RETURNING_TO_BASE", "COMPLETED"].includes(status);
                    const isTakeoffActive = (step === "TAKEOFF" || step === "PRE_FLIGHT" || step === "ASSIGNED" || step === "CREATED") && status !== "COMPLETED";

                    const isEnRouteDone = ["ARRIVED", "PACKAGE_DELIVERY", "DELIVERED", "RETURNING_TO_BASE", "RETURN_TO_BASE", "COMPLETED"].includes(step) || status === "RETURNING_TO_BASE" || status === "COMPLETED";
                    const isEnRouteActive = (step === "EN_ROUTE" || status === "IN_PROGRESS") && !isEnRouteDone;

                    const isDropDone = ["DELIVERED", "RETURNING_TO_BASE", "RETURN_TO_BASE", "COMPLETED"].includes(step) || status === "RETURNING_TO_BASE" || status === "COMPLETED" || activeMission.deliveryResult === "DELIVERED_SUCCESS";
                    const isDropActive = (step === "ARRIVED" || step === "PACKAGE_DELIVERY" || step === "DELIVERING") && !isDropDone;

                    const isReturnDone = step === "COMPLETED" || status === "COMPLETED";
                    const isReturnActive = (step === "RETURNING_TO_BASE" || step === "RETURN_TO_BASE" || status === "RETURNING_TO_BASE") && !isReturnDone;

                    const isDockedDone = status === "COMPLETED" || step === "COMPLETED";
                    const isDockedActive = status === "COMPLETED" || (isReturnActive && speedVal === 0);

                    return (
                      <ol className="waypoints-timeline flight-phases-timeline">
                        {/* 1. Takeoff */}
                        <li className={`wp-item ${isTakeoffDone ? "completed" : isTakeoffActive ? "active" : "pending"}`}>
                          <span className={`wp-num ${isTakeoffDone ? "done" : isTakeoffActive ? "active" : ""}`}>
                            {isTakeoffDone ? "✓" : "1"}
                          </span>
                          <div className="wp-content">
                            <div className="wp-main">
                              <strong>1. Takeoff & Departure</strong>
                              <span className="wp-desc">Base Depot (17.3850° N, 78.4867° E) • Ascent to 20m cruise altitude</span>
                            </div>
                            <span className={`phase-badge ${isTakeoffDone ? "badge-done" : isTakeoffActive ? "badge-active" : "badge-pending"}`}>
                              {isTakeoffDone ? "Departed" : isTakeoffActive ? "Takeoff" : "Standby"}
                            </span>
                          </div>
                        </li>

                        {/* 2. En-Route */}
                        <li className={`wp-item ${isEnRouteDone ? "completed" : isEnRouteActive ? "active" : "pending"}`}>
                          <span className={`wp-num ${isEnRouteDone ? "done" : isEnRouteActive ? "active" : ""}`}>
                            {isEnRouteDone ? "✓" : "2"}
                          </span>
                          <div className="wp-content">
                            <div className="wp-main">
                              <strong>2. En-Route Cruise</strong>
                              <span className="wp-desc">Air corridor to {activeMission.destination || "Destination"} • Alt {altitudeVal}m • Speed {speedVal} m/s</span>
                            </div>
                            <span className={`phase-badge ${isEnRouteDone ? "badge-done" : isEnRouteActive ? "badge-active" : "badge-pending"}`}>
                              {isEnRouteDone ? "En-Route Done" : isEnRouteActive ? "En Route" : "Pending"}
                            </span>
                          </div>
                        </li>

                        {/* 3. Package Drop / Delivery */}
                        <li className={`wp-item ${isDropDone ? "completed" : isDropActive ? "active" : "pending"}`}>
                          <span className={`wp-num ${isDropDone ? "done" : isDropActive ? "active" : ""}`}>
                            {isDropDone ? "✓" : "3"}
                          </span>
                          <div className="wp-content">
                            <div className="wp-main">
                              <strong>3. Package Delivery / Drop</strong>
                              <span className="wp-desc">
                                Destination: {activeMission.destination} • Pkg {activeMission.packageId || "Payload"}
                              </span>
                            </div>
                            <span className={`phase-badge ${isDropDone ? "badge-done" : isDropActive ? "badge-active" : "badge-pending"}`}>
                              {isDropDone ? "Delivered ✓" : isDropActive ? "Dropping" : "Scheduled"}
                            </span>
                          </div>
                        </li>

                        {/* 4. Return to Base */}
                        <li className={`wp-item ${isReturnDone ? "completed" : isReturnActive ? "active" : "pending"}`}>
                          <span className={`wp-num ${isReturnDone ? "done" : isReturnActive ? "active" : ""}`}>
                            {isReturnDone ? "✓" : "4"}
                          </span>
                          <div className="wp-content">
                            <div className="wp-main">
                              <strong>4. Return to Base Leg</strong>
                              <span className="wp-desc">Inbound vector to Hyderabad Base Depot • Energy reserve managed</span>
                            </div>
                            <span className={`phase-badge ${isReturnDone ? "badge-done" : isReturnActive ? "badge-active" : "badge-pending"}`}>
                              {isReturnDone ? "Return Complete" : isReturnActive ? "Returning" : "Pending"}
                            </span>
                          </div>
                        </li>

                        {/* 5. Docking Approach & Landing */}
                        <li className={`wp-item ${isDockedDone ? "completed" : isDockedActive ? "active" : "pending"}`}>
                          <span className={`wp-num ${isDockedDone ? "done" : isDockedActive ? "active" : ""}`}>
                            {isDockedDone ? "✓" : "5"}
                          </span>
                          <div className="wp-content">
                            <div className="wp-main">
                              <strong>5. Docking & Recharge</strong>
                              <span className="wp-desc">Depot Landing Pad • Auto-dock latch engaged & inductive recharge</span>
                            </div>
                            <span className={`phase-badge ${isDockedDone ? "badge-done" : isDockedActive ? "badge-active" : "badge-pending"}`}>
                              {isDockedDone ? "Docked" : isDockedActive ? "Approach" : "Pending"}
                            </span>
                          </div>
                        </li>
                      </ol>
                    );
                  })() : (
                    <div className="depot-idle-state">
                      <div className="depot-idle-icon">
                        <svg width="32" height="32" viewBox="0 0 24 24" fill="none" stroke="#2563eb" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                          <path d="M3 9l9-7 9 7v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z" />
                          <polyline points="9 22 9 12 15 12 15 22" />
                        </svg>
                      </div>
                      <strong>Docked at Hyderabad Base (Depot)</strong>
                      <p>17.3850° N, 78.4867° E • Pad Slot Assigned</p>
                      <div className="depot-idle-specs">
                        <span>Status: <em>Idle / Standby</em></span>
                        <span>Battery: <em>{formatBattery(battery)} (Charging)</em></span>
                        <span>Health: <em>Nominal 100%</em></span>
                      </div>
                      <Link to="/missions" className="btn btn-primary btn-sm" style={{ marginTop: 12 }}>
                        Assign New Mission →
                      </Link>
                    </div>
                  )}
                </div>
              </div>
            </div>
          </div>
        </div>
      )}

      {activeTab === "telemetry" && (
        <section className="card" style={{ padding: 24, marginTop: 16 }}>
          <h2>Detailed Telemetry Feed</h2>
          <p className="muted-text">Live sensor readings and telemetry packets received from {shortId} ({droneId})</p>
          <div className="telemetry-grid-view" style={{ display: "grid", gridTemplateColumns: "repeat(3, 1fr)", gap: 16, marginTop: 16 }}>
            <div className="drone-mini-metric"><span>Battery</span><strong>{formatBattery(battery)}</strong></div>
            <div className="drone-mini-metric"><span>Altitude</span><strong>{altitudeVal} m</strong></div>
            <div className="drone-mini-metric"><span>Ground Speed</span><strong>{speedVal} m/s</strong></div>
            <div className="drone-mini-metric"><span>Latitude</span><strong>{latVal}</strong></div>
            <div className="drone-mini-metric"><span>Longitude</span><strong>{lonVal}</strong></div>
            <div className="drone-mini-metric"><span>Heading</span><strong>{headingVal}°</strong></div>
            <div className="drone-mini-metric"><span>Connection Status</span><strong>{drone?.connectionStatus || "CONNECTED"}</strong></div>
            <div className="drone-mini-metric"><span>Flight State</span><strong>{drone?.flightState || "IDLE"}</strong></div>
            <div className="drone-mini-metric"><span>Telemetry Source</span><strong>{drone?.telemetrySource || "SIMULATED"}</strong></div>
          </div>
        </section>
      )}

      {activeTab === "timeline" && (
        <section className="card" style={{ padding: 24, marginTop: 16 }}>
          <h2>Mission History & Timeline</h2>
          <p className="muted-text">Historical records and assigned missions for {shortId}</p>
          {missions.length === 0 ? (
            <p className="muted-text" style={{ marginTop: 16 }}>No missions recorded for this drone yet.</p>
          ) : (
            <ul className="timeline" style={{ marginTop: 16 }}>
              {missions.map((m) => (
                <li key={m.missionId} className={`tone-${m.status === "COMPLETED" ? "success" : m.status === "FAILED" ? "danger" : "info"}`}>
                  <div className="timeline-main">
                    <strong>Mission: {m.missionId}</strong>
                    <span>Destination: {m.destination || "—"} • Status: {labelize(m.status)}</span>
                  </div>
                  <small>{formatDateTime(m.createdAt)}</small>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      {activeTab === "logs" && (
        <section className="card" style={{ padding: 24, marginTop: 16 }}>
          <h2>Flight Logs & Telemetry Events</h2>
          <p className="muted-text">Live event audit stream for {shortId}</p>
          <pre style={{ background: "#081528", color: "#60a5fa", padding: 16, borderRadius: 10, fontSize: 12, overflowX: "auto", marginTop: 16 }}>
            {`[${new Date().toLocaleTimeString()}] [TELEMETRY] Drone ${shortId} (${droneId}): Battery=${formatBattery(battery)}, Alt=${altitudeVal}m, Speed=${speedVal}m/s
[${new Date().toLocaleTimeString()}] [NAVIGATION] Coordinates: (${latVal}, ${lonVal}), Heading: ${headingVal}°
[${new Date().toLocaleTimeString()}] [STATUS] State: ${displayStatus}, ActiveMission: ${activeMission?.missionId || "NONE"}
[${new Date().toLocaleTimeString()}] [BASE] Home Depot: ${BASE_LOCATION.name} (17.3850, 78.4867)`}
          </pre>
        </section>
      )}
    </div>
  );
}
