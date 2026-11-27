import { useNavigate } from "react-router-dom";
import { formatShortId, useFleet } from "./fleetData";
import { EmptyState, Icon } from "./ui";

function DroneListIcon({ color }) {
  return (
    <svg
      width="24"
      height="24"
      viewBox="0 0 24 24"
      fill="none"
      stroke={color}
      strokeWidth="2.2"
      strokeLinecap="round"
      strokeLinejoin="round"
      className="fleet-drone-svg"
      aria-hidden="true"
    >
      <path d="M7 12h10M9 12V9M15 12V9M6 8h4M14 8h4M8 15l2 3h4l2-3" />
      <circle cx="12" cy="13" r="2.2" fill={color} />
      <circle cx="8" cy="8" r="1.4" fill={color} />
      <circle cx="16" cy="8" r="1.4" fill={color} />
    </svg>
  );
}

function getDroneBadge(drone) {
  const st = String(drone.status || "").toLowerCase();
  const conn = String(drone.connectionStatus || "").toUpperCase();
  const flight = String(drone.flightState || "").toUpperCase();
  const mission = String(drone.missionStatus || drone.mission || "").toUpperCase();
  const bat = drone.battery !== null && drone.battery !== undefined ? Math.round(Number(drone.battery)) : 100;

  if (st === "offline" || conn === "OFFLINE" || flight === "OFFLINE" || flight === "FAILED" || mission === "FAILED") {
    return {
      label: "Offline",
      color: "#ef4444",
      bg: "#fee2e2",
      textColor: "#b91c1c",
      batteryText: bat !== null ? `${bat}%` : "--",
    };
  }

  if (st === "returning to base" || flight === "RETURNING_TO_BASE" || mission === "RETURNING_TO_BASE") {
    return {
      label: "Returning",
      color: "#f59e0b",
      bg: "#fef3c7",
      textColor: "#b45309",
      batteryText: `${bat}%`,
    };
  }

  if (drone.lowBattery || st === "low battery" || flight === "LOW_BATTERY" || bat <= 20) {
    return {
      label: "Low Battery",
      color: "#f59e0b",
      bg: "#fef3c7",
      textColor: "#b45309",
      batteryText: `${bat}%`,
    };
  }

  if (st === "in flight" || flight === "IN_FLIGHT" || mission === "IN_PROGRESS" || st === "en route") {
    return {
      label: "En Route",
      color: "#2563eb",
      bg: "#dbeafe",
      textColor: "#1d4ed8",
      batteryText: `${bat}%`,
    };
  }

  return {
    label: "Online",
    color: "#10b981",
    bg: "#dcfce7",
    textColor: "#15803d",
    batteryText: `${bat}%`,
  };
}

export default function FleetPanel() {
  const navigate = useNavigate();
  const { filteredDrones, drones, stats, search, setSearch, filter, setFilter, selectedId, selectDrone, loading, apiError } = useFleet();

  const enRouteCount = drones.filter(
    (d) => d.status === "In Flight" || d.status === "Returning to Base" || d.flightState === "IN_FLIGHT" || d.flightState === "RETURNING_TO_BASE"
  ).length;

  return (
    <section className="card fleet-panel" aria-label="Fleet list">
      <div className="card-header fleet-panel-header">
        <h2>Fleet List</h2>
        <select
          className="select fleet-filter"
          aria-label="Filter drones"
          value={filter}
          onChange={(event) => setFilter(event.target.value)}
        >
          <option value="All">All Drones ({stats.total})</option>
          <option value="Online">Online ({stats.online})</option>
          <option value="In Flight">En Route ({enRouteCount})</option>
          <option value="Offline">Offline ({stats.offline})</option>
          <option value="Low Battery">Low Battery ({stats.lowBattery})</option>
        </select>
      </div>

      <div className="fleet-panel-search">
        <label className="search-input">
          <Icon name="search" size={16} />
          <input
            type="search"
            className="input"
            aria-label="Search drones"
            placeholder="Search drones…"
            value={search}
            onChange={(event) => setSearch(event.target.value)}
          />
        </label>
      </div>

      <div className="fleet-panel-list">
        {loading && <div className="muted-text fleet-panel-note">Loading fleet…</div>}
        {!loading && apiError && (
          <EmptyState icon="alert" title="Fleet unavailable">
            Drone data could not be loaded from the backend.
          </EmptyState>
        )}
        {!loading && !apiError && filteredDrones.length === 0 && (
          <EmptyState icon="fleet" title="No drones found">
            {search || filter !== "All" ? "No drones match the current search or filter." : "The backend has not registered any drones yet."}
          </EmptyState>
        )}
        {filteredDrones.map((drone) => {
          const badge = getDroneBadge(drone);
          const shortId = formatShortId(drone.id);
          const isSelected = selectedId === drone.id;

          return (
            <div
              key={drone.id}
              className={`fleet-row ${isSelected ? "is-selected" : ""}`}
            >
              <button
                type="button"
                className="fleet-row-main"
                onClick={() => selectDrone(drone)}
                aria-pressed={isSelected}
              >
                <span className="fleet-icon-wrap" style={{ color: badge.color }}>
                  <DroneListIcon color={badge.color} />
                </span>
                <span className="fleet-row-id">
                  <strong>{shortId}</strong>
                </span>
                <span
                  className="fleet-status-pill"
                  style={{
                    backgroundColor: badge.bg,
                    color: badge.textColor,
                  }}
                >
                  {badge.label}
                </span>
                <b className="fleet-row-battery">{badge.batteryText}</b>
                <span
                  className="fleet-chevron"
                  role="button"
                  tabIndex={0}
                  onClick={(e) => {
                    e.stopPropagation();
                    navigate(`/drones/${encodeURIComponent(drone.id)}`);
                  }}
                  onKeyDown={(e) => {
                    if (e.key === "Enter") navigate(`/drones/${encodeURIComponent(drone.id)}`);
                  }}
                  aria-label={`Open details for ${shortId}`}
                >
                  <Icon name="chevronRight" size={16} />
                </span>
              </button>
            </div>
          );
        })}
      </div>
    </section>
  );
}
