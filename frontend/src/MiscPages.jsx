import { useCallback, useMemo, useState } from "react";
import { useNavigate } from "react-router-dom";
import { BASE_LOCATION, useFleet } from "./fleetData";
import { Banner, EmptyState, Icon, PageHeader, StatusPill, formatDateTime, relativeTime } from "./ui";

const SEVERITY_ICON = { danger: "alert", warning: "battery", info: "undo" };

export function Alerts() {
  const navigate = useNavigate();
  const { alerts, loading, apiError, setMissionSearch, markAlertAsRead, markAllAlertsAsRead } = useFleet();
  const [severityFilter, setSeverityFilter] = useState("all");

  const filteredAlerts = useMemo(() => {
    if (severityFilter === "all") return alerts;
    return alerts.filter((a) => a.severity === severityFilter);
  }, [alerts, severityFilter]);

  const unreadCount = alerts.filter((a) => !a.read).length;

  const open = useCallback(
    (alert) => {
      if (!alert.read && markAlertAsRead) {
        markAlertAsRead(alert.id);
      }
      if (alert.droneId) navigate(`/drones/${encodeURIComponent(alert.droneId)}`);
      else if (alert.missionId) {
        setMissionSearch(alert.missionId);
        navigate("/missions");
      }
    },
    [markAlertAsRead, navigate, setMissionSearch]
  );

  return (
    <div className="alerts-page">
      <PageHeader
        title="Alerts & System Notifications"
        subtitle="Real-time event logging and alerts for missions, drones, and telemetry events"
      >
        {unreadCount > 0 && (
          <button
            type="button"
            className="btn btn-soft btn-sm"
            onClick={markAllAlertsAsRead}
          >
            <Icon name="check" size={15} /> Mark All as Read ({unreadCount})
          </button>
        )}
      </PageHeader>

      {apiError && <Banner tone="danger">{apiError}</Banner>}

      <div className="card" style={{ marginBottom: 16 }}>
        <div className="filter-bar" style={{ padding: "10px 14px", display: "flex", gap: 8, alignItems: "center" }}>
          <span style={{ fontSize: "13px", fontWeight: 600, color: "var(--ink-500)" }}>Filter Severity:</span>
          {["all", "danger", "warning", "info"].map((sev) => (
            <button
              key={sev}
              type="button"
              className={`btn btn-sm ${severityFilter === sev ? "btn-primary" : "btn-ghost"}`}
              onClick={() => setSeverityFilter(sev)}
              style={{ textTransform: "capitalize", padding: "4px 12px", fontSize: "12px" }}
            >
              {sev}
            </button>
          ))}
          <span style={{ marginLeft: "auto", fontSize: "12px", color: "var(--ink-500)" }}>
            {filteredAlerts.length} alert{filteredAlerts.length === 1 ? "" : "s"} shown
          </span>
        </div>
      </div>

      {filteredAlerts.length === 0 ? (
        <section className="card">
          <EmptyState icon="shield" title={loading ? "Loading…" : "No alerts found"}>
            {loading
              ? "Connecting to alert notification feed…"
              : severityFilter !== "all"
                ? `No active ${severityFilter} alerts.`
                : "No abnormal events recorded. All drones and missions operating normally."}
          </EmptyState>
        </section>
      ) : (
        <ul className="alert-list">
          {filteredAlerts.map((alert) => {
            const timeText = alert.timestamp
              ? relativeTime(alert.timestamp) || formatDateTime(alert.timestamp)
              : "--";

            return (
              <li
                key={alert.id}
                className={`alert-item sev-${alert.severity} ${alert.read ? "is-read" : "is-unread"}`}
                style={{
                  display: "flex",
                  alignItems: "center",
                  gap: 14,
                  padding: "14px 18px",
                  background: alert.read ? "#ffffff" : "#f8fafc",
                  borderLeft: `4px solid ${
                    alert.severity === "danger"
                      ? "#ef4444"
                      : alert.severity === "warning"
                        ? "#f59e0b"
                        : "#2563eb"
                  }`,
                  marginBottom: 8,
                  borderRadius: 8,
                  border: "1px solid var(--line)",
                }}
              >
                <Icon name={SEVERITY_ICON[alert.severity] || "alert"} size={22} />
                <div style={{ flex: 1, minWidth: 0 }}>
                  <div style={{ display: "flex", alignItems: "center", gap: 8, marginBottom: 2 }}>
                    <strong>{alert.title}</strong>
                    {!alert.read && (
                      <span
                        style={{
                          fontSize: "10px",
                          fontWeight: 700,
                          background: "#dbeafe",
                          color: "#1d4ed8",
                          padding: "1px 6px",
                          borderRadius: 99,
                        }}
                      >
                        NEW
                      </span>
                    )}
                    <small style={{ color: "var(--ink-400)", marginLeft: "auto" }}>{timeText}</small>
                  </div>
                  <span style={{ color: "var(--ink-600)", fontSize: "13px" }}>{alert.detail}</span>
                </div>
                <div style={{ display: "flex", gap: 6 }}>
                  {!alert.read && markAlertAsRead && (
                    <button
                      type="button"
                      className="btn btn-ghost btn-sm"
                      onClick={() => markAlertAsRead(alert.id)}
                      title="Mark as read"
                    >
                      <Icon name="check" size={14} />
                    </button>
                  )}
                  {(alert.droneId || alert.missionId) && (
                    <button
                      type="button"
                      className="btn btn-ghost btn-sm"
                      onClick={() => open(alert)}
                    >
                      {alert.droneId ? "Open drone" : "Open mission"}
                    </button>
                  )}
                </div>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}

export function Analytics() {
  return (
    <div>
      <PageHeader title="Analytics" subtitle="Fleet and mission analytics" />
      <section className="card">
        <EmptyState icon="chart" title="Analytics is not available yet">
          The backend does not provide historical analytics data, so no charts are shown rather than showing made-up numbers.
        </EmptyState>
      </section>
    </div>
  );
}

export function Settings({ currentUser, onLogout }) {
  const {
    webSocketStatus,
    webSocketLive,
    apiError,
    telemetrySourceLabel,
    simulationStatus,
    simulationBusy,
    simulationNotice,
    setSimulationNotice,
    toggleSimulation,
  } = useFleet();
  const name = currentUser?.displayName || currentUser?.username || "Operator";

  return (
    <div>
      <PageHeader title="Settings" subtitle="Session, connection and simulation controls" />
      {simulationNotice && <Banner tone="info" onClose={() => setSimulationNotice("")}>{simulationNotice}</Banner>}

      <div className="settings-grid">
        <section className="card">
          <div className="card-header"><h2>Session</h2></div>
          <div className="card-body">
            <dl className="ops-list">
              <div><dt>Signed in as</dt><dd>{name}</dd></div>
              {currentUser?.username && currentUser.username !== name && (
                <div><dt>Username</dt><dd>{currentUser.username}</dd></div>
              )}
              <div><dt>Home base</dt><dd>{BASE_LOCATION.name} ({BASE_LOCATION.latitude.toFixed(4)}, {BASE_LOCATION.longitude.toFixed(4)})</dd></div>
            </dl>
            <button type="button" className="btn btn-ghost" onClick={onLogout} style={{ marginTop: 14 }}>
              <Icon name="logout" size={16} /> Sign out
            </button>
          </div>
        </section>

        <section className="card">
          <div className="card-header"><h2>Connection</h2></div>
          <div className="card-body">
            <dl className="ops-list">
              <div>
                <dt>Live telemetry</dt>
                <dd><StatusPill tone={webSocketLive ? "success" : "warning"}>{webSocketStatus}</StatusPill></dd>
              </div>
              <div>
                <dt>Fleet API</dt>
                <dd><StatusPill tone={apiError ? "danger" : "success"}>{apiError ? "Unavailable" : "Reachable"}</StatusPill></dd>
              </div>
              <div><dt>Telemetry source</dt><dd>{telemetrySourceLabel}</dd></div>
            </dl>
          </div>
        </section>

        <section className="card">
          <div className="card-header">
            <div>
              <h2>Simulated telemetry</h2>
              <p>Local simulation only; routes are not geocoded or physical flight.</p>
            </div>
          </div>
          <div className="card-body">
            <div className="simulation-box">
              <strong>Status: {simulationStatus ? (simulationStatus.enabled ? "Running" : "Stopped") : "Unknown"}</strong>
              <button
                type="button"
                className={`btn btn-sm ${simulationStatus?.enabled ? "btn-ghost" : "btn-primary"}`}
                onClick={toggleSimulation}
                disabled={simulationBusy || simulationStatus === null}
              >
                {simulationBusy ? "Please wait…" : simulationStatus?.enabled ? "Stop simulation" : "Start simulation"}
              </button>
            </div>
          </div>
        </section>
      </div>
    </div>
  );
}
