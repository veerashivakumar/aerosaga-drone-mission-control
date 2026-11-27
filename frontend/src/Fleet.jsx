import { useNavigate } from "react-router-dom";
import { useFleet } from "./fleetData";
import {
  Banner,
  BatteryBar,
  EmptyState,
  Icon,
  PageHeader,
  Spinner,
  StatusPill,
  droneStateLabel,
  droneTone,
  formatNumber,
  labelize,
  relativeTime,
} from "./ui";

export default function Fleet() {
  const navigate = useNavigate();
  const { filteredDrones, drones, stats, search, setSearch, filter, setFilter, selectedId, selectDrone, loading, apiError } = useFleet();

  const enRouteCount = drones.filter(
    (d) => d.status === "In Flight" || d.status === "Returning to Base" || d.flightState === "IN_FLIGHT" || d.flightState === "RETURNING_TO_BASE"
  ).length;

  return (
    <div>
      <PageHeader title="Fleet" subtitle="Search the fleet and open a drone to see live telemetry and commands" />
      {apiError && <Banner tone="danger">{apiError}</Banner>}

      <section className="card">
        <div className="filter-bar">
          <label className="search-input">
            <Icon name="search" size={16} />
            <input
              type="search"
              className="input"
              aria-label="Search by drone ID"
              placeholder="Search by Drone ID…"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
            />
          </label>
          <select className="select" aria-label="Filter drones" value={filter} onChange={(event) => setFilter(event.target.value)}>
            <option value="All">All Drones ({stats?.total ?? drones.length})</option>
            <option value="Online">Online ({stats?.online ?? 0})</option>
            <option value="In Flight">In Flight ({enRouteCount})</option>
            <option value="Offline">Offline ({stats?.offline ?? 0})</option>
            <option value="Low Battery">Low Battery ({stats?.lowBattery ?? 0})</option>
          </select>
          <span className="filter-bar-count">{filteredDrones.length} of {drones.length} drones</span>
        </div>

        {loading ? (
          <Spinner label="Loading fleet…" />
        ) : filteredDrones.length === 0 ? (
          <EmptyState icon="fleet" title="No drones found">
            {apiError
              ? "Drone data could not be loaded from the backend."
              : search || filter !== "All"
                ? "No drones match the current search or filter."
                : "The backend has not registered any drones yet."}
          </EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="data-table responsive-table">
              <thead>
                <tr>
                  <th>Drone ID</th>
                  <th>Connection</th>
                  <th>Battery</th>
                  <th>Altitude</th>
                  <th>Mission</th>
                  <th>Location</th>
                  <th>Last telemetry</th>
                  <th className="col-actions">Action</th>
                </tr>
              </thead>
              <tbody>
                {filteredDrones.map((drone) => (
                  <tr
                    key={drone.id}
                    className={selectedId === drone.id ? "is-selected" : ""}
                    onClick={() => selectDrone(drone)}
                  >
                    <td data-label="Drone ID" className="cell-id">{drone.id}</td>
                    <td data-label="Connection">
                      <StatusPill tone={droneTone(drone)}>{droneStateLabel(drone)}</StatusPill>
                    </td>
                    <td data-label="Battery"><BatteryBar value={drone.battery} low={drone.lowBattery} /></td>
                    <td data-label="Altitude" className="cell-mono">{formatNumber(drone.altitude, 0, " m", "--")}</td>
                    <td data-label="Mission">{labelize(drone.missionStatus || drone.mission)}</td>
                    <td data-label="Location" className="cell-mono">
                      {drone.lat === null || drone.lon === null
                        ? <span className="muted-text">No telemetry</span>
                        : `${drone.lat.toFixed(4)}, ${drone.lon.toFixed(4)}`}
                    </td>
                    <td data-label="Last telemetry" className="cell-mono">
                      {relativeTime(drone.timestamp) || <span className="muted-text">None</span>}
                    </td>
                    <td data-label="Action" className="col-actions">
                      <button
                        type="button"
                        className="btn btn-soft btn-sm"
                        onClick={(event) => {
                          event.stopPropagation();
                          selectDrone(drone);
                          navigate(`/drones/${encodeURIComponent(drone.id)}`);
                        }}
                      >
                        View
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
