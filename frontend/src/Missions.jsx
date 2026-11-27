import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { Link } from "react-router-dom";
import { useFleet, formatShortId } from "./fleetData";
import {
  Banner,
  EmptyState,
  Icon,
  PageHeader,
  Spinner,
  StatusPill,
  droneTone,
  formatDateTime,
  labelize,
  missionTone,
  useDismiss,
} from "./ui";
import "./Missions.css";

const TABS = [
  { id: "all", label: "All Missions", test: () => true },
  {
    id: "active",
    label: "Active",
    test: (status) => ["PENDING", "IN_PROGRESS", "PAUSED", "RETURNING_TO_BASE"].includes(status),
  },
  { id: "completed", label: "Completed", test: (status) => status === "COMPLETED" },
  { id: "failed", label: "Failed", test: (status) => status === "FAILED" || status === "ABORTED" },
  { id: "cancelled", label: "Cancelled", test: (status) => status === "CANCELLED" },
];

const STATUS_OPTIONS = [
  ["All", "All statuses"],
  ["PENDING", "Pending"],
  ["IN_PROGRESS", "In progress"],
  ["PAUSED", "Paused"],
  ["RETURNING_TO_BASE", "Returning to base"],
  ["COMPLETED", "Completed"],
  ["FAILED", "Failed"],
  ["ABORTED", "Aborted"],
  ["CANCELLED", "Cancelled"],
];

const normStatus = (mission) => String(mission?.status || "UNKNOWN").toUpperCase();

/** Delivery stage steps */
const STAGE_ORDER = [
  "MISSION_CREATED",
  "DRONE_ASSIGNED",
  "PRE_FLIGHT",
  "TAKEOFF",
  "EN_ROUTE",
  "ARRIVED",
  "PACKAGE_DELIVERY",
  "DELIVERED",
  "RETURNING_TO_BASE",
  "COMPLETED",
];

const STAGES_SEQUENCE = [
  { key: "MISSION_CREATED", label: "1. Mission Created", desc: "Order recorded in mission control" },
  { key: "DRONE_ASSIGNED", label: "2. Drone Assigned", desc: "Autonomous vehicle allocated" },
  { key: "PRE_FLIGHT", label: "3. Pre-Flight Check", desc: "Sensors, motor & battery verified" },
  { key: "TAKEOFF", label: "4. Takeoff", desc: "Ascending to cruise altitude" },
  { key: "EN_ROUTE", label: "5. Navigate to Destination", desc: "Simulated waypoint flight" },
  { key: "ARRIVED", label: "6. Arrival at Delivery Location", desc: "Hovering over drop coordinates" },
  { key: "PACKAGE_DELIVERY", label: "7. Package Delivery / Drop", desc: "Winch payload release" },
  { key: "DELIVERED", label: "8. Delivery Confirmation", desc: "Drop sensor & optical confirmation" },
  { key: "RETURNING_TO_BASE", label: "9. Return to Base", desc: "Flight back to home station" },
  { key: "COMPLETED", label: "10. Mission Completed", desc: "Safely docked & mission closed" },
];

function getStageIndex(mission) {
  if (!mission) return 0;
  if (mission.status === "COMPLETED") return STAGE_ORDER.length - 1;
  const step = String(mission.currentStep || "").toUpperCase();
  if (step === "RETURN_TO_BASE" || step === "DOCKING") return 8;
  const idx = STAGE_ORDER.indexOf(step);
  if (idx >= 0) return idx;
  if (mission.status === "RETURNING_TO_BASE") return 8;
  if (mission.status === "IN_PROGRESS") return 4;
  if (mission.droneId) return 1;
  return 0;
}

function getStageBadge(mission) {
  const step = mission?.currentStep;
  const labels = {
    MISSION_CREATED: "Created",
    DRONE_ASSIGNED: "Assigned",
    PRE_FLIGHT: "Pre-Flight",
    TAKEOFF: "Takeoff",
    EN_ROUTE: "En-Route",
    ARRIVED: "Arrived",
    PACKAGE_DELIVERY: "Delivering",
    DELIVERED: "Delivered",
    RETURNING_TO_BASE: "Returning",
    RETURN_TO_BASE: "Returning",
    DOCKING: "Landing",
    COMPLETED: "Completed",
    FAILED: "Failed",
    ABORTED: "Aborted",
    CANCELLED: "Cancelled",
  };
  if (step && labels[step]) return labels[step];
  if (mission?.status === "COMPLETED") return "Completed";
  if (mission?.status === "RETURNING_TO_BASE") return "Returning to Base";
  if (mission?.status === "IN_PROGRESS") return "In Flight";
  return labelize(mission?.status || "Pending");
}

function DeliveryBadge({ mission }) {
  const res = mission.deliveryResult;
  const isDelivered = res === "DELIVERED_SUCCESS" || mission.currentStep === "DELIVERED" || mission.status === "COMPLETED";
  if (isDelivered) {
    return <span className="delivery-badge confirmed">✓ Confirmed</span>;
  }
  if (["IN_PROGRESS", "RETURNING_TO_BASE"].includes(mission.status)) {
    return <span className="delivery-badge in-transit">In Transit</span>;
  }
  if (["FAILED", "ABORTED"].includes(mission.status)) {
    return <span className="delivery-badge failed">Failed</span>;
  }
  return <span className="delivery-badge pending">—</span>;
}

/** Mission ID Cell with copy button and tooltip feedback */
function MissionIdCell({ missionId }) {
  const [copied, setCopied] = useState(false);

  const copyToClipboard = (e) => {
    e.stopPropagation();
    if (!missionId) return;
    navigator.clipboard?.writeText(missionId).then(() => {
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    }).catch(() => {
      // Fallback
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    });
  };

  return (
    <div className="mission-id-cell" title={`Full Mission ID: ${missionId}`}>
      <span className="mission-id-text">{missionId}</span>
      <button
        type="button"
        className={`btn-copy-id ${copied ? "copied" : ""}`}
        onClick={copyToClipboard}
        title={copied ? "Copied to clipboard!" : "Copy Mission ID"}
        aria-label={`Copy mission ID ${missionId}`}
      >
        <Icon name={copied ? "check" : "copy"} size={13} />
      </button>
    </div>
  );
}

function MissionProgressBar({ mission, drone }) {
  const st = normStatus(mission);
  let pct;

  if (st === "COMPLETED") {
    pct = 100;
  } else if (st === "PENDING" || st === "CREATED") {
    pct = 0;
  } else if (st === "CANCELLED" || st === "ABORTED" || st === "FAILED") {
    // Retain progress up to the point of cancellation/failure, but strictly NEVER 100%
    if (mission.progress != null && mission.progress > 0) {
      pct = Math.min(80, Math.round(mission.progress));
    } else {
      const idx = getStageIndex(mission);
      pct = Math.min(80, Math.max(0, Math.round(((idx + 1) / STAGE_ORDER.length) * 100)));
    }
  } else {
    // Active mission: check drone's progress if drone is assigned to THIS mission
    const isDroneOnThisMission = drone && (drone.currentMission === mission.missionId || drone.id === mission.droneId);
    if (isDroneOnThisMission && drone.missionProgressPercent != null && drone.missionProgressPercent > 0) {
      pct = Math.round(drone.missionProgressPercent);
    } else if (mission.progress != null && mission.progress >= 0) {
      pct = Math.round(mission.progress);
    } else {
      const idx = getStageIndex(mission);
      pct = Math.round(((idx + 1) / STAGE_ORDER.length) * 100);
    }
  }

  // Double guard: cancelled or failed missions are NEVER 100%
  if (st === "CANCELLED" || st === "ABORTED" || st === "FAILED") {
    pct = Math.min(80, Math.max(0, Math.round(pct)));
  } else {
    pct = Math.min(100, Math.max(0, Math.round(pct)));
  }

  const fillColor = st === "COMPLETED" ? "#10b981"
    : st === "CANCELLED" ? "#94a3b8"
    : (st === "FAILED" || st === "ABORTED") ? "#ef4444"
    : st === "RETURNING_TO_BASE" ? "#f59e0b"
    : st === "PENDING" ? "#cbd5e1"
    : "#2563eb";

  return (
    <div className="mission-progress-bar" title={`Progress: ${pct}% (${labelize(st)})`}>
      <div className="progress-track">
        <div className="progress-fill" style={{ width: `${pct}%`, backgroundColor: fillColor }} />
      </div>
      <span className="progress-text" style={{ color: st === "CANCELLED" ? "#64748b" : "#334155" }}>
        {pct}%
      </span>
    </div>
  );
}

/** Which actions the backend accepts for a mission */
function allowedActions(status) {
  const controllable = ["PENDING", "IN_PROGRESS", "PAUSED", "RETURNING_TO_BASE"].includes(status);
  return {
    storm: ["PENDING", "IN_PROGRESS"].includes(status),
    abort: controllable,
    return: ["PENDING", "IN_PROGRESS", "PAUSED"].includes(status),
    cancel: controllable,
  };
}

/* ---------------------------------------------------------------- workflow */
function WorkflowDag({ workflowState }) {
  const currentState = String(
    typeof workflowState === "string"
      ? workflowState
      : workflowState?.workflowState ||
        workflowState?.state ||
        workflowState?.status ||
        "UNKNOWN"
  ).toUpperCase();

  const node = (state, label) => (
    <span className={`wf-node ${currentState === state ? "current" : ""}`}>
      <strong>{label}</strong>
      <small>{state}</small>
    </span>
  );
  const arrow = <span className="wf-arrow" aria-hidden="true">→</span>;

  return (
    <section className="wf" aria-label="Mission workflow DAG">
      <div className="wf-heading">
        <strong>Workflow</strong>
        <span>Current: {currentState.replaceAll("_", " ")}</span>
      </div>

      <div className="wf-row">
        {node("STARTED", "Mission started")}
        {arrow}
        {node("IN_PROGRESS", "Delivery")}
      </div>

      <div className="wf-branches">
        <div className="wf-branch">
          <small>Normal delivery</small>
          {node("COMPLETED", "Mission completed")}
        </div>
        <div className="wf-branch">
          <small>Offline recovery</small>
          <div className="wf-row">
            {node("WAITING_FOR_RECONNECTION", "Waiting for reconnection")}
            {arrow}
            {node("IN_PROGRESS", "Resume delivery")}
            {arrow}
            {node("COMPLETED", "Completed")}
          </div>
          <div className="wf-row">
            {node("WAITING_FOR_RECONNECTION", "Reconnection timeout")}
            {arrow}
            {node("RETURNING_TO_BASE", "Return to base")}
            {arrow}
            {node("COMPLETED", "Completed")}
          </div>
        </div>
        <div className="wf-branch">
          <small>Emergency abort</small>
          <div className="wf-row">
            {node("RETURNING_TO_BASE", "Returning to base")}
            {arrow}
            {node("ABORTED", "Mission aborted")}
          </div>
        </div>
        <div className="wf-branch">
          <small>Operator cancellation</small>
          {node("CANCELLED", "Mission cancelled")}
        </div>
        <div className="wf-branch">
          <small>Failure terminal state</small>
          {node("FAILED", "Mission failed")}
        </div>
      </div>

      <p className="wf-note">
        Supported workflow transitions. Highlighting shows the current state, not a recorded history of every transition.
      </p>
    </section>
  );
}

/* -------------------------------------------------------------- row actions */
function RowMenu({ mission, status, busy, onAction }) {
  const [rect, setRect] = useState(null);
  const buttonRef = useRef(null);
  const menuRef = useRef(null);
  const allowed = allowedActions(status);

  const close = () => setRect(null);
  useDismiss(menuRef, close, Boolean(rect));
  useEffect(() => {
    if (!rect) return undefined;
    window.addEventListener("scroll", close, true);
    window.addEventListener("resize", close);
    return () => {
      window.removeEventListener("scroll", close, true);
      window.removeEventListener("resize", close);
    };
  }, [rect]);

  const toggle = () => {
    if (rect) return close();
    const box = buttonRef.current.getBoundingClientRect();
    const menuHeight = 190;
    const below = box.bottom + menuHeight < window.innerHeight;
    setRect({
      top: below ? box.bottom + 6 : box.top - menuHeight - 6,
      right: Math.max(8, window.innerWidth - box.right),
    });
  };

  const items = [
    { key: "return", label: "Return to base", icon: "undo" },
    { key: "cancel", label: "Cancel mission", icon: "ban" },
    { key: "abort", label: "Emergency abort", icon: "octagon", danger: true },
    { key: "storm", label: "Storm test (10 s)", icon: "storm" },
  ];

  return (
    <>
      <button
        ref={buttonRef}
        type="button"
        className="icon-btn"
        onClick={toggle}
        disabled={busy}
        aria-haspopup="menu"
        aria-expanded={Boolean(rect)}
        aria-label={`More actions for ${mission.missionId}`}
      >
        <Icon name="dots" size={18} />
      </button>
      {rect &&
        createPortal(
          <div ref={menuRef} className="row-menu" role="menu" style={{ top: rect.top, right: rect.right }}>
            {items.map((item) => (
              <button
                key={item.key}
                type="button"
                role="menuitem"
                className={item.danger ? "danger" : ""}
                disabled={!allowed[item.key]}
                onClick={() => {
                  close();
                  onAction(mission, item.key);
                }}
              >
                <Icon name={item.icon} size={16} /> {item.label}
              </button>
            ))}
          </div>,
          document.body
        )}
    </>
  );
}

/* ----------------------------------------------------------- create dialog */
const RECOMMENDED_DESTINATIONS = [
  { name: "Alpha Station Sector 4", zone: "Industrial Logistics Hub" },
  { name: "HITEC City Tech Hub", zone: "Cyberabad Sector 2" },
  { name: "Banjara Hills Medical Bay", zone: "Healthcare Corridor" },
  { name: "Gachibowli Logistics Center", zone: "Financial District" },
  { name: "Jubilee Hills Delivery Bay", zone: "Commercial Sector" },
  { name: "Secunderabad Express Depot", zone: "North Transit Zone" },
  { name: "Begumpet Cargo Terminal", zone: "Airport Freight Hub" },
  { name: "Madhapur Commercial Point", zone: "West Transit Corridor" },
];

function CreateMissionDialog({ onClose }) {
  const { drones, selectedId, createMission, missionBusy } = useFleet();
  const [droneId, setDroneId] = useState(selectedId || "AUTO");
  const [destination, setDestination] = useState("Alpha Station Sector 4");
  const [packageId, setPackageId] = useState(() => `PKG-${Math.floor(1000 + Math.random() * 9000)}`);
  const [error, setError] = useState("");
  const destinationInputRef = useRef(null);

  useEffect(() => {
    // Focus destination input once on mount so user can start typing immediately
    destinationInputRef.current?.focus();
    const onKey = (event) => {
      if (event.key === "Escape") {
        onClose?.();
      }
    };
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, [onClose]);

  const effectiveDrone = droneId || "AUTO";

  const submit = async (event) => {
    event.preventDefault();
    if (!destination.trim()) {
      setError("Please enter a destination or pick from recommendations.");
      return;
    }
    setError("");
    const targetDroneId = effectiveDrone === "AUTO" ? "" : effectiveDrone;
    const ok = await createMission({
      droneId: targetDroneId,
      destination: destination.trim(),
      packageId: packageId.trim() || undefined,
    });
    if (ok) onClose();
  };

  return createPortal(
    <div className="modal-layer" role="presentation">
      <button type="button" className="modal-scrim" aria-label="Close" onClick={onClose} />
      <form className="modal" onSubmit={submit} role="dialog" aria-modal="true" aria-labelledby="create-mission-title">
        <header>
          <div>
            <h2 id="create-mission-title">Create Mission</h2>
            <p>Assign a simulated delivery destination and package to a drone.</p>
          </div>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Close dialog">
            <Icon name="close" size={18} />
          </button>
        </header>

        <div className="modal-body">
          <div className="field">
            <label htmlFor="mission-drone">Drone Assignment</label>
            <select
              id="mission-drone"
              value={effectiveDrone}
              onChange={(event) => setDroneId(event.target.value)}
              required
            >
              <option value="AUTO">⚡ Auto-assign available drone (recommended)</option>
              {drones.map((drone) => (
                <option key={drone.id} value={drone.id}>
                  {drone.id} ({formatShortId(drone.id)}) — {drone.status} — Battery {drone.battery === null ? "--" : `${drone.battery}%`}
                </option>
              ))}
            </select>
            <span className="hint">Auto-assign picks an idle drone with sufficient battery.</span>
          </div>

          <div className="field">
            <label htmlFor="mission-package">Package ID</label>
            <div className="input-with-clear">
              <input
                id="mission-package"
                type="text"
                placeholder="e.g. PKG-1042"
                value={packageId}
                onChange={(event) => setPackageId(event.target.value)}
                maxLength={50}
                required
              />
              <button
                type="button"
                className="btn-input-action"
                onClick={() => setPackageId(`PKG-${Math.floor(1000 + Math.random() * 9000)}`)}
                title="Generate new package ID"
              >
                🎲
              </button>
            </div>
            <span className="hint">Package identifier for tracking simulated delivery.</span>
          </div>

          <div className="field">
            <div className="field-label-row">
              <label htmlFor="mission-destination">Destination</label>
              <span className="field-action-hint">Type custom location or pick preset below</span>
            </div>

            {/* Recommended destinations chips */}
            <div className="destination-chips" aria-label="Recommended destinations">
              <span className="chips-title">Recommended:</span>
              <div className="chips-row">
                {RECOMMENDED_DESTINATIONS.map((preset) => (
                  <button
                    key={preset.name}
                    type="button"
                    className={`destination-chip ${destination === preset.name ? "active" : ""}`}
                    onClick={() => {
                      setDestination(preset.name);
                      destinationInputRef.current?.focus();
                    }}
                    title={preset.zone}
                  >
                    📍 {preset.name}
                  </button>
                ))}
              </div>
            </div>

            <div className="input-with-clear">
              <input
                id="mission-destination"
                ref={destinationInputRef}
                type="text"
                list="destination-presets-list"
                placeholder="Type location name or coordinates (e.g. Jubilee Hills, or 17.44, 78.38)"
                value={destination}
                onChange={(event) => setDestination(event.target.value)}
                maxLength={100}
                autoComplete="off"
                required
              />
              {destination && (
                <button
                  type="button"
                  className="btn-clear-input"
                  onClick={() => {
                    setDestination("");
                    destinationInputRef.current?.focus();
                  }}
                  title="Clear destination field to type freely"
                  aria-label="Clear destination"
                >
                  ✕
                </button>
              )}
            </div>
            <datalist id="destination-presets-list">
              {RECOMMENDED_DESTINATIONS.map((p) => (
                <option key={p.name} value={p.name}>
                  {p.zone}
                </option>
              ))}
            </datalist>
            <span className="hint">Freely type any custom sector, address, or latitude/longitude coordinates.</span>
          </div>

          {error && <Banner tone="danger">{error}</Banner>}

          <div className="lifecycle" aria-label="Delivery Sequence">
            <strong>Simulated Delivery Sequence</strong>
            <ol>
              <li><StatusPill tone="neutral">1. Created</StatusPill></li>
              <li><StatusPill tone="neutral">2. Assigned</StatusPill></li>
              <li><StatusPill tone="info">3. Pre-Flight</StatusPill></li>
              <li><StatusPill tone="info">4. Takeoff</StatusPill></li>
              <li><StatusPill tone="info">5. En-Route</StatusPill></li>
              <li><StatusPill tone="info">6. Arrival</StatusPill></li>
              <li><StatusPill tone="info">7. Package Drop</StatusPill></li>
              <li><StatusPill tone="success">8. Delivered</StatusPill></li>
              <li><StatusPill tone="warning">9. Return-to-Base</StatusPill></li>
              <li><StatusPill tone="success">10. Completed</StatusPill></li>
            </ol>
            <p>
              Temporal orchestrates durable activities while the drone physically navigates to the destination.
            </p>
          </div>
        </div>

        <footer>
          <button type="button" className="btn btn-ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="btn btn-primary" disabled={missionBusy || drones.length === 0}>
            {missionBusy ? "Please wait…" : "Create & Start Mission"}
          </button>
        </footer>
      </form>
    </div>,
    document.body
  );
}

/* ------------------------------------------------------------- detail drawer */
function MissionDrawer({ onClose, onAction }) {
  const { missionDetails, missions, missionBusy, drones } = useFleet();
  const live = missions.find((m) => m.missionId === missionDetails?.mission?.missionId);
  const mission = { ...missionDetails?.mission, ...(live || {}) };
  const status = normStatus(mission);
  const allowed = allowedActions(status);
  const assignedDrone = drones.find((d) => d.id === mission.droneId);

  useEffect(() => {
    const onKey = (event) => event.key === "Escape" && onClose();
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, [onClose]);

  const workflowLabel =
    mission.workflowId ||
    (typeof missionDetails.workflowState === "string"
      ? missionDetails.workflowState
      : missionDetails.workflowState?.workflowState ||
        missionDetails.workflowState?.state ||
        missionDetails.workflowState?.status ||
        (missionDetails.workflowState ? JSON.stringify(missionDetails.workflowState) : "Workflow Not Available"));

  const stageIdx = getStageIndex(mission);

  return createPortal(
    <div className="modal-layer drawer-layer" role="presentation">
      <button type="button" className="modal-scrim" aria-label="Close details" onClick={onClose} />
      <aside className="drawer" role="dialog" aria-modal="true" aria-labelledby="mission-drawer-title">
        <header>
          <div>
            <small>Mission Details</small>
            <h2 id="mission-drawer-title" style={{ fontFamily: "var(--font-mono, monospace)", fontSize: "16px", marginTop: 4 }}>
              {mission.missionId}
            </h2>
          </div>
          <StatusPill tone={missionTone(status)}>{labelize(status)}</StatusPill>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Close details">
            <Icon name="close" size={18} />
          </button>
        </header>

        <div className="drawer-body">
          {missionDetails.loading && <Spinner label="Loading mission details…" />}

          <dl className="detail-grid">
            <div><dt>Drone</dt><dd>{mission.droneId ? <Link to={`/drones/${encodeURIComponent(mission.droneId)}`}>{mission.droneId} ({formatShortId(mission.droneId)})</Link> : "—"}</dd></div>
            <div><dt>Package ID</dt><dd>{mission.packageId || "—"}</dd></div>
            <div><dt>Destination</dt><dd>{mission.destination || "—"}</dd></div>
            <div><dt>Current Stage</dt><dd><span className="stage-pill">{getStageBadge(mission)}</span></dd></div>
            <div><dt>Delivery Status</dt><dd><DeliveryBadge mission={mission} /></dd></div>
            <div><dt>Delivery Result</dt><dd>{mission.deliveryResult || (mission.status === "COMPLETED" ? "DELIVERED_SUCCESS" : mission.status === "CANCELLED" ? "CANCELLED" : mission.status === "FAILED" || mission.status === "ABORTED" ? "FAILED" : "IN_PROGRESS")}</dd></div>
            {mission.deliveredAt && <div><dt>Delivered At</dt><dd>{formatDateTime(mission.deliveredAt)}</dd></div>}
            <div><dt>Created</dt><dd>{formatDateTime(mission.createdAt)}</dd></div>
            <div className="wide"><dt>Temporal Workflow ID</dt><dd className="cell-mono">{workflowLabel}</dd></div>
            {assignedDrone && (
              <>
                <div><dt>Drone Battery</dt><dd>{assignedDrone.battery != null ? `${assignedDrone.battery}%` : "—"}</dd></div>
                <div><dt>Altitude / Speed</dt><dd>{assignedDrone.altitude ?? "0"}m / {assignedDrone.speed ?? "0"}m/s</dd></div>
                <div><dt>Distance to Target</dt><dd>{assignedDrone.distanceToDestinationKm != null ? `${assignedDrone.distanceToDestinationKm} km` : "—"}</dd></div>
                <div><dt>Waypoints</dt><dd>{assignedDrone.currentWaypointIndex != null && assignedDrone.totalWaypoints != null ? `${assignedDrone.currentWaypointIndex}/${assignedDrone.totalWaypoints}` : "—"}</dd></div>
              </>
            )}
            {mission.failureCode && <div><dt>Failure code</dt><dd>{mission.failureCode}</dd></div>}
            {mission.recoveryOutcome && mission.recoveryOutcome !== "NONE" && (
              <div><dt>Recovery outcome</dt><dd>{labelize(mission.recoveryOutcome)}</dd></div>
            )}
            {mission.recoveryOutcome && mission.recoveryOutcome !== "NONE" && mission.recoveryDetails && (
              <div className="wide"><dt>Recovery details</dt><dd>{mission.recoveryDetails}</dd></div>
            )}
          </dl>

          <div className="drawer-actions">
            <button type="button" className="btn btn-ghost btn-sm" disabled={missionBusy || !allowed.return}
              onClick={() => onAction(mission, "return")}>
              <Icon name="undo" size={15} /> Return to base
            </button>
            <button type="button" className="btn btn-ghost btn-sm" disabled={missionBusy || !allowed.cancel}
              onClick={() => onAction(mission, "cancel")}>
              <Icon name="ban" size={15} /> Cancel
            </button>
            <button type="button" className="btn btn-danger btn-sm" disabled={missionBusy || !allowed.abort}
              onClick={() => onAction(mission, "abort")}>
              <Icon name="octagon" size={15} /> Abort
            </button>
            <button type="button" className="btn btn-ghost btn-sm" disabled={missionBusy || !allowed.storm}
              title="Starts a short 10-second storm test"
              onClick={() => onAction(mission, "storm")}>
              <Icon name="storm" size={15} /> Storm test
            </button>
          </div>

          {/* 10-Step Stage Timeline */}
          <section className="mission-timeline-card">
            <h4>10-Step Simulated Delivery Lifecycle</h4>
            <div className="mission-timeline-list">
              {STAGES_SEQUENCE.map((stage, idx) => {
                let statusClass = "pending";
                if (status === "FAILED" || status === "ABORTED") {
                  if (idx === stageIdx) statusClass = "failed";
                  else if (idx < stageIdx) statusClass = "done";
                } else if (idx < stageIdx || status === "COMPLETED") {
                  statusClass = "done";
                } else if (idx === stageIdx) {
                  statusClass = "active";
                }
                return (
                  <div key={stage.key} className={`timeline-step ${statusClass}`}>
                    <span className="timeline-bullet" />
                    <div className="timeline-info">
                      <strong>{stage.label}</strong>
                      <small>{stage.desc}</small>
                    </div>
                  </div>
                );
              })}
            </div>
          </section>

          <WorkflowDag workflowState={missionDetails.workflowState} />
        </div>
      </aside>
    </div>,
    document.body
  );
}

/* ------------------------------------------------------------------- page */
export default function Missions() {
  const {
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
    runMissionAction,
    drones,
  } = useFleet();
  const [tab, setTab] = useState("all");
  const [creating, setCreating] = useState(false);
  const handleCloseCreate = useCallback(() => setCreating(false), []);

  const safeMissions = useMemo(
    () => (Array.isArray(missions) ? missions.filter(Boolean) : []),
    [missions]
  );

  const counts = useMemo(
    () =>
      Object.fromEntries(
        TABS.map((t) => [t.id, safeMissions.filter((m) => t.test(normStatus(m))).length])
      ),
    [safeMissions]
  );

  // Synchronize Tab and Dropdown:
  // If user picks a specific status from dropdown, sync tab if needed
  const handleDropdownChange = (newStatus) => {
    setMissionStatusFilter(newStatus);
    if (newStatus === "All") {
      // keep current tab
    } else if (["PENDING", "IN_PROGRESS", "PAUSED", "RETURNING_TO_BASE"].includes(newStatus)) {
      if (tab !== "all" && tab !== "active") setTab("all");
    } else if (newStatus === "COMPLETED") {
      if (tab !== "all" && tab !== "completed") setTab("all");
    } else if (newStatus === "FAILED" || newStatus === "ABORTED") {
      if (tab !== "all" && tab !== "failed") setTab("all");
    } else if (newStatus === "CANCELLED") {
      if (tab !== "all" && tab !== "cancelled") setTab("all");
    }
  };

  const handleTabChange = (newTab) => {
    setTab(newTab);
    // If the currently selected status in dropdown directly contradicts this tab, reset dropdown to 'All'
    if (missionStatusFilter !== "All") {
      const tabObj = TABS.find((t) => t.id === newTab);
      if (tabObj && !tabObj.test(missionStatusFilter)) {
        setMissionStatusFilter("All");
      }
    }
  };

  const activeTab = TABS.find((t) => t.id === tab) || TABS[0];

  const visible = useMemo(() => {
    const q = missionSearch.trim().toLowerCase();
    const normQ = q.replace(/[\s-_]+/g, "");

    return safeMissions.filter((m) => {
      const st = normStatus(m);
      if (!activeTab.test(st)) return false;
      if (missionStatusFilter !== "All" && st !== missionStatusFilter) return false;

      if (q) {
        const mid = String(m.missionId || "").toLowerCase();
        const did = String(m.droneId || "").toLowerCase();
        const shortDid = formatShortId(m.droneId).toLowerCase();
        const dest = String(m.destination || "").toLowerCase();
        const pkg = String(m.packageId || "").toLowerCase();

        const match =
          mid.includes(q) ||
          did.includes(q) ||
          shortDid.includes(q) ||
          dest.includes(q) ||
          pkg.includes(q) ||
          mid.replace(/[\s-_]+/g, "").includes(normQ) ||
          did.replace(/[\s-_]+/g, "").includes(normQ);

        if (!match) return false;
      }
      return true;
    });
  }, [safeMissions, activeTab, missionStatusFilter, missionSearch]);
  const filtering = Boolean(missionSearch.trim()) || missionStatusFilter !== "All" || tab !== "all";

  const handleAction = (mission, action) => {
    if (action === "abort" && !window.confirm(`Send an emergency abort for mission ${mission.missionId}?`)) return;
    if (action === "cancel" && !window.confirm(`Cancel mission ${mission.missionId}?`)) return;
    runMissionAction(mission, action);
  };

  return (
    <div className="missions-page">
      <PageHeader title="Missions" subtitle="Create and monitor autonomous drone missions">
        <button type="button" className="btn btn-primary" onClick={() => setCreating(true)}>
          <Icon name="plus" size={18} /> Create Mission
        </button>
      </PageHeader>

      {missionNotice && (
        <Banner
          tone={/unable|fail|select a drone|error|incorrect/i.test(missionNotice) ? "danger" : "success"}
          onClose={() => setMissionNotice("")}
        >
          {missionNotice}
        </Banner>
      )}

      <section className="card">
        <div className="tabs" role="tablist" aria-label="Mission groups">
          {TABS.map((t) => (
            <button
              key={t.id}
              type="button"
              role="tab"
              aria-selected={tab === t.id}
              className={tab === t.id ? "active" : ""}
              onClick={() => handleTabChange(t.id)}
            >
              {t.label} <b>{counts[t.id] ?? 0}</b>
            </button>
          ))}
        </div>

        <div className="filter-bar">
          <label className="search-input">
            <Icon name="search" size={16} />
            <input
              type="search"
              className="input"
              aria-label="Search missions"
              placeholder="Search by mission ID, drone, or destination…"
              value={missionSearch}
              onChange={(event) => setMissionSearch(event.target.value)}
            />
          </label>
          <select
            className="select"
            aria-label="Filter missions by status"
            value={missionStatusFilter}
            onChange={(event) => handleDropdownChange(event.target.value)}
          >
            {STATUS_OPTIONS.map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </select>
          {filtering && (
            <button
              type="button"
              className="btn btn-ghost btn-sm"
              onClick={() => {
                setMissionSearch("");
                setMissionStatusFilter("All");
                setTab("all");
              }}
            >
              Clear filters
            </button>
          )}
          <span className="filter-bar-count">{visible.length} shown</span>
        </div>

        {!missionsLoaded ? (
          <Spinner label="Loading missions…" />
        ) : visible.length === 0 ? (
          <EmptyState icon="missions" title={filtering ? "No missions match your filters" : "No missions found"}>
            {filtering
              ? "Try a different search, status or tab."
              : "Create a mission to get started. It will appear here as soon as the backend records it."}
            {!filtering && (
              <button type="button" className="btn btn-primary btn-sm" onClick={() => setCreating(true)} style={{ marginTop: 8 }}>
                <Icon name="plus" size={16} /> Create Mission
              </button>
            )}
          </EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="data-table responsive-table mission-table">
              <thead>
                <tr>
                  <th>Mission ID</th>
                  <th>Drone ID</th>
                  <th>Type</th>
                  <th>Destination</th>
                  <th>Status</th>
                  <th>Start Time</th>
                  <th>Progress</th>
                  <th className="col-actions">Actions</th>
                </tr>
              </thead>
              <tbody>
                {visible.map((mission) => {
                  const status = normStatus(mission);
                  const drone = drones.find((d) => d.id === mission.droneId);
                  const shortDroneId = formatShortId(mission.droneId);
                  const tone = droneTone(drone);
                  const droneColor = tone === "danger" ? "#ef4444"
                    : tone === "warning" ? "#f59e0b"
                    : tone === "info" ? "#2563eb"
                    : "#10b981";

                  const missionType = mission.type || mission.missionType || "Delivery";
                  const startTimeText = mission.startTime || (mission.createdAt ? formatDateTime(mission.createdAt) : "--");

                  return (
                    <tr key={mission.missionId}>
                      <td data-label="Mission ID" className="cell-id">
                        <MissionIdCell missionId={mission.missionId} />
                      </td>
                      <td data-label="Drone ID">
                        {mission.droneId ? (
                          <Link
                            className="drone-short-pill-link"
                            style={{ color: droneColor, borderColor: droneColor }}
                            to={`/drones/${encodeURIComponent(mission.droneId)}`}
                          >
                            {shortDroneId}
                          </Link>
                        ) : (
                          <span className="muted-text">—</span>
                        )}
                      </td>
                      <td data-label="Type" className="cell-type">
                        {missionType}
                      </td>
                      <td data-label="Destination" className="cell-mono">
                        {mission.destination || "—"}
                      </td>
                      <td data-label="Status">
                        <StatusPill tone={missionTone(status)}>{labelize(status)}</StatusPill>
                      </td>
                      <td data-label="Start Time" className="cell-mono">
                        {startTimeText}
                      </td>
                      <td data-label="Progress">
                        <MissionProgressBar mission={mission} drone={drone} />
                      </td>
                      <td data-label="Actions" className="col-actions">
                        <div className="row-actions">
                          <button
                            type="button"
                            className="btn btn-view-pill"
                            onClick={() => runMissionAction(mission, "details")}
                            disabled={missionBusy}
                          >
                            View
                          </button>
                          <RowMenu mission={mission} status={status} busy={missionBusy} onAction={handleAction} />
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {drones.length === 0 && missionsLoaded && (
        <p className="muted-text" style={{ marginTop: 10 }}>No drones are registered, so new missions cannot be created yet.</p>
      )}

      {creating && <CreateMissionDialog onClose={handleCloseCreate} />}
      {missionDetails && (
        <MissionDrawer onClose={() => setMissionDetails(null)} onAction={handleAction} />
      )}
    </div>
  );
}
