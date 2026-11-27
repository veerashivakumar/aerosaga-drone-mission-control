import { Link, useNavigate } from "react-router-dom";
import { formatShortId, useFleet } from "./fleetData";
import DeferredFleetMap from "./DeferredFleetMap";
import FleetPanel from "./FleetPanel";
import {
  Banner,
  EmptyState,
  Icon,
  PageHeader,
  StatusPill,
  formatDateTime,
  labelize,
  missionTone,
  relativeTime,
} from "./ui";
import "./Dashboard.css";

function StatCard({ title, value, icon, tone, trend, trendDir = "up" }) {
  const isUp = trendDir === "up";
  const trendClass = tone === "danger" ? "trend-down" : tone === "warning" ? "trend-warning" : "trend-up";

  return (
    <div className="stat-card">
      <span className={`stat-icon tone-${tone}`}>
        <Icon name={icon} size={24} />
      </span>
      <div className="stat-card-content">
        <p className="stat-card-title">{title}</p>
        <div className="stat-card-value-row">
          <strong className="stat-card-value">{value}</strong>
          {trend && (
            <span className={`stat-card-trend ${trendClass}`}>
              <span className="trend-arrow">{isUp ? "↑" : "↓"}</span> {trend}
            </span>
          )}
        </div>
      </div>
    </div>
  );
}

export default function Dashboard() {
  const navigate = useNavigate();
  const {
    drones,
    stats,
    selectedDrone,
    selectDrone,
    missions,
    apiError,
    loading,
    telemetrySourceLabel,
    webSocketStatus,
    webSocketLive,
    simulationStatus,
    simulationBusy,
    simulationNotice,
    setSimulationNotice,
    toggleSimulation,
  } = useFleet();

  const recentMissions = missions.slice(0, 6);
  const openDetails = (drone) => navigate(`/drones/${encodeURIComponent(drone.id)}`);

  return (
    <div className="dashboard">
      <div className="dashboard-top-header">
        <PageHeader title="Dashboard" subtitle="Monitor and coordinate your autonomous drone fleet in real time">
          <span className={`live-chip ${webSocketLive ? "is-live" : ""}`} role="status">
            <i /> {webSocketLive ? "System Live" : webSocketStatus}
          </span>
        </PageHeader>
      </div>

      {apiError && <Banner tone="danger">{apiError}</Banner>}
      {simulationNotice && (
        <Banner tone="info" onClose={() => setSimulationNotice("")}>{simulationNotice}</Banner>
      )}

      {/* 5 KPI Stat Cards reflecting real backend metrics */}
      <section className="stat-grid" aria-label="Fleet statistics">
        <StatCard title="Total Drones" value={stats.total} icon="fleet" tone="info" />
        <StatCard title="Online" value={stats.online} icon="fleet" tone="success" />
        <StatCard title="Offline" value={stats.offline} icon="pin" tone="danger" />
        <StatCard title="Low Battery" value={stats.lowBattery} icon="battery" tone="warning" />
        <StatCard title="Active Missions" value={stats.activeMissions} icon="package" tone="violet" />
      </section>

      {/* Main Grid: Live Map + Fleet List matching Image 2 */}
      <div className="dashboard-grid">
        <section className="card map-card" aria-label="Fleet map">
          <DeferredFleetMap
            drones={drones}
            selectedDrone={selectedDrone}
            onSelectDrone={selectDrone}
            onOpenDetails={openDetails}
            variant="compact"
          />
        </section>
        <FleetPanel />
      </div>

      {/* Lower Section: Mission Activity & Operations */}
      <div className="dashboard-lower">
        <section className="card" aria-label="Mission activity">
          <div className="card-header">
            <div>
              <h2>Mission Activity</h2>
              <p>Autonomous drone missions executed via Temporal workflows</p>
            </div>
            <Link to="/missions" className="btn btn-ghost btn-sm">View all missions →</Link>
          </div>
          <div className="card-body activity-body">
            {recentMissions.length === 0 ? (
              <EmptyState icon="missions" title="No missions yet">
                Create a mission from the Missions page to see activity here.
              </EmptyState>
            ) : (
              <ul className="activity-list">
                {recentMissions.map((mission) => (
                  <li key={mission.missionId}>
                    <div className="activity-info">
                      <strong>{mission.missionId}</strong>
                      <span className="activity-drone-dest">
                        <span className="activity-drone-tag">{formatShortId(mission.droneId) || "Unassigned"}</span>
                        {mission.destination ? ` → ${mission.destination}` : ""}
                      </span>
                    </div>
                    <div className="activity-meta">
                      <StatusPill tone={missionTone(mission.status)}>{labelize(mission.status)}</StatusPill>
                      <small>{relativeTime(mission.createdAt) || formatDateTime(mission.createdAt)}</small>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </section>

        <section className="card" aria-label="Operations status">
          <div className="card-header">
            <div>
              <h2>Operations & Fleet Telemetry</h2>
              <p>Telemetry stream, base coordinates & simulator</p>
            </div>
          </div>
          <div className="card-body ops-body">
            <dl className="ops-list">
              <div>
                <dt>Telemetry Source</dt>
                <dd>{loading ? "Loading…" : apiError ? "API unavailable" : telemetrySourceLabel}</dd>
              </div>
              <div>
                <dt>Home Depot</dt>
                <dd>Hyderabad Base (17.3850° N, 78.4867° E)</dd>
              </div>
              <div>
                <dt>Selected Drone</dt>
                <dd>
                  {selectedDrone ? (
                    <button type="button" className="link-button" onClick={() => openDetails(selectedDrone)}>
                      {selectedDrone.id} ({formatShortId(selectedDrone.id)}) <Icon name="arrowRight" size={14} />
                    </button>
                  ) : "None (click map or fleet list)"}
                </dd>
              </div>
            </dl>

            <div className="simulation-box">
              <div>
                <strong>Simulation Engine: {simulationStatus ? (simulationStatus.enabled ? "Active" : "Stopped") : "Active"}</strong>
                <small>Simulates autonomous flight, waypoint navigation, battery drain & return-to-base.</small>
              </div>
              <button
                type="button"
                className={`btn btn-sm ${simulationStatus?.enabled ? "btn-ghost" : "btn-primary"}`}
                onClick={toggleSimulation}
                disabled={simulationBusy || simulationStatus === null}
                aria-pressed={Boolean(simulationStatus?.enabled)}
              >
                {simulationBusy ? "Please wait…" : simulationStatus?.enabled ? "Stop Simulation" : "Start Simulation"}
              </button>
            </div>
          </div>
        </section>
      </div>
    </div>
  );
}
