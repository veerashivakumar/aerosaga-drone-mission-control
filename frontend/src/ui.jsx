import { useEffect, useRef } from "react";

/* -------------------------------------------------------------------------
 * Icons: tiny inline stroke icons (no extra dependency).
 * ---------------------------------------------------------------------- */
const ICONS = {
  dashboard: (
    <>
      <rect x="3" y="3" width="7" height="9" rx="1.6" />
      <rect x="14" y="3" width="7" height="5" rx="1.6" />
      <rect x="14" y="12" width="7" height="9" rx="1.6" />
      <rect x="3" y="16" width="7" height="5" rx="1.6" />
    </>
  ),
  missions: (
    <>
      <rect x="5" y="4" width="14" height="17" rx="2" />
      <path d="M9 4.5V3h6v1.5" />
      <path d="M9 11h6M9 15h4" />
    </>
  ),
  fleet: (
    <>
      <circle cx="5" cy="6" r="2.2" />
      <circle cx="19" cy="6" r="2.2" />
      <circle cx="5" cy="18" r="2.2" />
      <circle cx="19" cy="18" r="2.2" />
      <path d="M7 7.5l3 3M17 7.5l-3 3M7 16.5l3-3M17 16.5l-3-3" />
      <rect x="9.5" y="9.5" width="5" height="5" rx="1.5" />
    </>
  ),
  pin: (
    <>
      <path d="M12 21s7-6.2 7-11.5A7 7 0 0 0 5 9.5C5 14.8 12 21 12 21z" />
      <circle cx="12" cy="9.5" r="2.5" />
    </>
  ),
  bell: (
    <>
      <path d="M6 16v-5a6 6 0 1 1 12 0v5l1.5 2h-15z" />
      <path d="M10 21h4" />
    </>
  ),
  chart: (
    <>
      <path d="M4 20V4M4 20h16" />
      <path d="M8 16v-5M12 16V8M16 16v-3" />
    </>
  ),
  settings: (
    <>
      <circle cx="12" cy="12" r="3" />
      <circle cx="12" cy="12" r="7.6" strokeDasharray="3.1 2.5" />
    </>
  ),
  search: (
    <>
      <circle cx="11" cy="11" r="6.5" />
      <path d="M16 16l4.5 4.5" />
    </>
  ),
  plus: <path d="M12 5v14M5 12h14" />,
  minus: <path d="M5 12h14" />,
  eye: (
    <>
      <path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z" />
      <circle cx="12" cy="12" r="3" />
    </>
  ),
  eyeOff: (
    <>
      <path d="M3 3l18 18" />
      <path d="M10.6 5.1A10 10 0 0 1 12 5c6.4 0 10 7 10 7a17 17 0 0 1-3.2 4M6.5 6.6A17 17 0 0 0 2 12s3.6 7 10 7a9.8 9.8 0 0 0 4.2-.9" />
      <path d="M9.9 9.9a3 3 0 0 0 4.2 4.2" />
    </>
  ),
  mail: (
    <>
      <rect x="3" y="5" width="18" height="14" rx="2.2" />
      <path d="M3.5 7l8.5 6 8.5-6" />
    </>
  ),
  lock: (
    <>
      <rect x="5" y="10.5" width="14" height="10" rx="2.2" />
      <path d="M8 10.5V8a4 4 0 0 1 8 0v2.5" />
    </>
  ),
  chevronRight: <path d="M9 5l7 7-7 7" />,
  chevronDown: <path d="M5 9l7 7 7-7" />,
  arrowRight: <path d="M5 12h14M13 6l6 6-6 6" />,
  menu: <path d="M4 6.5h16M4 12h16M4 17.5h16" />,
  close: <path d="M6 6l12 12M18 6L6 18" />,
  battery: (
    <>
      <rect x="3" y="7.5" width="16" height="9" rx="2.2" />
      <path d="M21.5 10.5v3" />
      <path d="M6.5 10.5v3" />
    </>
  ),
  package: (
    <>
      <path d="M12 3l8 4.5v9L12 21l-8-4.5v-9z" />
      <path d="M4 7.5l8 4.5 8-4.5M12 12v9" />
    </>
  ),
  alert: (
    <>
      <path d="M12 3.5l9.5 16.5h-19z" />
      <path d="M12 10v4.5M12 17.4v.01" />
    </>
  ),
  home: (
    <>
      <path d="M3.5 11L12 4l8.5 7" />
      <path d="M6 9.5V20h12V9.5" />
    </>
  ),
  send: <path d="M21 3L10 14M21 3l-6.5 18-4-7-7-4z" />,
  refresh: (
    <>
      <path d="M20 11a8 8 0 0 0-14.5-4M4 4v4h4" />
      <path d="M4 13a8 8 0 0 0 14.5 4M20 20v-4h-4" />
    </>
  ),
  logout: (
    <>
      <path d="M10 4H5.5A1.5 1.5 0 0 0 4 5.5v13A1.5 1.5 0 0 0 5.5 20H10" />
      <path d="M15 8l4 4-4 4M19 12H9" />
    </>
  ),
  check: <path d="M5 12.5l4.5 4.5L19 7.5" />,
  user: (
    <>
      <circle cx="12" cy="8" r="3.6" />
      <path d="M4.5 20c.8-4 3.7-6 7.5-6s6.7 2 7.5 6" />
    </>
  ),
  users: (
    <>
      <circle cx="9" cy="8.5" r="3.2" />
      <path d="M3 19.5c.7-3.4 3-5 6-5s5.3 1.6 6 5" />
      <path d="M16 5.6a3.2 3.2 0 0 1 0 5.8M18 14.7c1.8.6 2.7 2.2 3 4.8" />
    </>
  ),
  layers: (
    <>
      <path d="M12 3.5l9 4.7-9 4.7-9-4.7z" />
      <path d="M3 12.5l9 4.7 9-4.7M3 16.8l9 4.7 9-4.7" />
    </>
  ),
  maximize: (
    <>
      <path d="M15 3h6v6M9 21H3v-6M21 3l-7 7M3 21l7-7" />
    </>
  ),
  target: (
    <>
      <circle cx="12" cy="12" r="7" />
      <circle cx="12" cy="12" r="2.2" />
      <path d="M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3" />
    </>
  ),
  shield: (
    <>
      <path d="M12 3l7.5 3v5.6c0 4.6-3.1 8-7.5 9.4-4.4-1.4-7.5-4.8-7.5-9.4V6z" />
      <path d="M8.8 12.2l2.2 2.2 4.2-4.4" />
    </>
  ),
  storm: (
    <>
      <path d="M17 15.5A4.5 4.5 0 0 0 16 6.7 6 6 0 0 0 4.5 9 4 4 0 0 0 7 16.5" />
      <path d="M12.5 11l-2.5 4h4l-2.5 4" />
    </>
  ),
  undo: (
    <>
      <path d="M9 14L4 9l5-5" />
      <path d="M4 9h10a6 6 0 0 1 0 12h-3" />
    </>
  ),
  ban: (
    <>
      <circle cx="12" cy="12" r="9" />
      <path d="M5.6 5.6l12.8 12.8" />
    </>
  ),
  octagon: (
    <>
      <path d="M8 3h8l5 5v8l-5 5H8l-5-5V8z" />
      <path d="M12 8v5M12 16.5v.01" />
    </>
  ),
  dots: (
    <>
      <circle cx="5" cy="12" r="1.3" fill="currentColor" />
      <circle cx="12" cy="12" r="1.3" fill="currentColor" />
      <circle cx="19" cy="12" r="1.3" fill="currentColor" />
    </>
  ),
  clock: (
    <>
      <circle cx="12" cy="12" r="9" />
      <path d="M12 7v5l3.2 2" />
    </>
  ),
  expand: <path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5" />,
  signal: <path d="M5 19v-3M10 19v-6M15 19V9M20 19V5" />,
  compass: (
    <>
      <circle cx="12" cy="12" r="9" />
      <path d="M15.5 8.5l-2 5-5 2 2-5z" />
    </>
  ),
  copy: (
    <>
      <rect x="9" y="9" width="13" height="13" rx="2" ry="2" />
      <path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1" />
    </>
  ),
};

export function Icon({ name, size = 18, className = "", strokeWidth = 1.8, ...rest }) {
  return (
    <svg
      className={`icon ${className}`}
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={strokeWidth}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
      {...rest}
    >
      {ICONS[name] || null}
    </svg>
  );
}

/* -------------------------------------------------------------------------
 * Brand
 * ---------------------------------------------------------------------- */
export function DroneMark({ size = 44, className = "" }) {
  return (
    <svg
      className={`drone-mark ${className}`}
      width={size}
      height={(size * 40) / 64}
      viewBox="0 0 64 40"
      fill="none"
      aria-hidden="true"
    >
      <g stroke="currentColor" strokeLinecap="round" strokeLinejoin="round">
        <path d="M3 6.5h21M40 6.5h21" strokeWidth="3.4" />
        <path d="M13.5 8v7M50.5 8v7" strokeWidth="2.6" />
        <path d="M13.5 15l11 6M50.5 15l-11 6" strokeWidth="3.2" />
        <path d="M24 33c-1.6 2.2-1.8 4-1 5.5M40 33c1.6 2.2 1.8 4 1 5.5" strokeWidth="2.4" />
      </g>
      <path
        d="M23 21c1.5-3.2 5.2-4.6 9-4.6s7.5 1.4 9 4.6l1.6 8.2c.3 1.6-.5 3-2 3.8-2.4 1.3-5.2 1.9-8.6 1.9s-6.2-.6-8.6-1.9c-1.5-.8-2.3-2.2-2-3.8z"
        fill="currentColor"
      />
    </svg>
  );
}

export function Brand({ subtitle = "Drone Mission Control", tone = "light" }) {
  return (
    <div className={`brand-lockup brand-${tone}`}>
      <DroneMark size={46} />
      <div>
        <strong>
          Aero<span>Saga</span>
        </strong>
        <small>{subtitle}</small>
      </div>
    </div>
  );
}

/* -------------------------------------------------------------------------
 * Status helpers
 * ---------------------------------------------------------------------- */
export function StatusPill({ tone = "neutral", children, dot = true }) {
  return (
    <span className={`status-pill tone-${tone}`}>
      {dot && <i aria-hidden="true" />}
      {children}
    </span>
  );
}

export function missionTone(status) {
  switch (String(status || "").toUpperCase()) {
    case "COMPLETED":
      return "success";
    case "IN_PROGRESS":
      return "info";
    case "PENDING":
      return "neutral";
    case "PAUSED":
    case "RETURNING_TO_BASE":
    case "WAITING_FOR_RECONNECTION":
      return "warning";
    case "FAILED":
    case "ABORTED":
      return "danger";
    case "CANCELLED":
      return "muted";
    default:
      return "neutral";
  }
}

export function labelize(value, fallback = "Unknown") {
  if (value === null || value === undefined || value === "") return fallback;
  const text = String(value).replaceAll("_", " ").toLowerCase();
  return text.charAt(0).toUpperCase() + text.slice(1);
}

export function droneTone(drone) {
  if (!drone) return "muted";
  const st = String(drone.status || "").toLowerCase();
  const conn = String(drone.connectionStatus || "").toUpperCase();
  const flight = String(drone.flightState || "").toUpperCase();

  if (st === "offline" || conn === "OFFLINE" || flight === "FAILED" || flight === "OFFLINE") return "danger";
  if (drone.lowBattery || st === "low battery" || flight === "LOW_BATTERY") return "warning";
  if (st === "in flight" || flight === "IN_FLIGHT" || st === "en route") return "info";
  if (st === "returning to base" || flight === "RETURNING_TO_BASE") return "warning";
  if (st === "online" || conn === "CONNECTED") return "success";
  return "muted";
}

export function droneStateLabel(drone) {
  if (!drone) return "Unknown";
  if (drone.flightState === "FAILED" || drone.missionStatus === "FAILED") return "Failed";
  if (drone.status === "Offline" || drone.connectionStatus === "OFFLINE") return "Offline";
  if (drone.lowBattery || drone.status === "Low Battery" || drone.flightState === "LOW_BATTERY") return "Low Battery";
  if (drone.status === "In Flight" || drone.flightState === "IN_FLIGHT") return "In Flight";
  if (drone.status === "Returning to Base" || drone.flightState === "RETURNING_TO_BASE") return "Returning to Base";
  if (drone.status === "Paused" || drone.flightState === "WAITING_FOR_RECOVERY") return "Paused";
  return drone.status || "Online";
}

export function formatDateTime(value, fallback = "Not recorded") {
  if (!value) return fallback;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? fallback : date.toLocaleString();
}

export function relativeTime(value, now = Date.now()) {
  if (!value) return null;
  const then = new Date(value).getTime();
  if (Number.isNaN(then)) return null;
  const seconds = Math.max(0, Math.round((now - then) / 1000));
  if (seconds < 5) return "just now";
  if (seconds < 60) return `${seconds} secs ago`;
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 48) return `${hours} h ago`;
  return `${Math.round(hours / 24)} days ago`;
}

export function formatNumber(value, digits = 0, unit = "", fallback = "No telemetry") {
  if (value === null || value === undefined || value === "") return fallback;
  const number = Number(value);
  if (!Number.isFinite(number)) return fallback;
  return `${number.toFixed(digits)}${unit}`;
}

/* -------------------------------------------------------------------------
 * Small shared widgets
 * ---------------------------------------------------------------------- */
export function BatteryBar({ value, low = false }) {
  if (value === null || value === undefined) {
    return <span className="muted-text">No telemetry</span>;
  }
  const level = Math.max(0, Math.min(100, Number(value)));
  const tone = low || level <= 20 ? "danger" : level <= 40 ? "warning" : "success";
  return (
    <span className="battery-bar" title={`${level}%`}>
      <span className="battery-track">
        <i className={`tone-${tone}`} style={{ width: `${level}%` }} />
      </span>
      <b>{level}%</b>
    </span>
  );
}

export function EmptyState({ icon = "search", title, children, action }) {
  return (
    <div className="empty-state" role="status">
      <span className="empty-icon">
        <Icon name={icon} size={22} />
      </span>
      <strong>{title}</strong>
      {children && <p>{children}</p>}
      {action}
    </div>
  );
}

export function Spinner({ label = "Loading…" }) {
  return (
    <div className="spinner-wrap" role="status">
      <span className="spinner" aria-hidden="true" />
      <span>{label}</span>
    </div>
  );
}

export function PageHeader({ title, subtitle, children }) {
  return (
    <div className="page-header">
      <div>
        <h1>{title}</h1>
        {subtitle && <p>{subtitle}</p>}
      </div>
      {children && <div className="page-header-actions">{children}</div>}
    </div>
  );
}

export function Banner({ tone = "info", children, onClose }) {
  return (
    <div className={`banner tone-${tone}`} role={tone === "danger" ? "alert" : "status"}>
      <span>{children}</span>
      {onClose && (
        <button type="button" className="banner-close" onClick={onClose} aria-label="Dismiss">
          <Icon name="close" size={14} />
        </button>
      )}
    </div>
  );
}

/** Tiny SVG trend line drawn only from values really received this session. */
export function Sparkline({ values, tone = "info" }) {
  const points = (values || []).filter((v) => Number.isFinite(v));
  if (points.length < 2) {
    return <div className="sparkline sparkline-empty">Collecting samples…</div>;
  }
  const min = Math.min(...points);
  const max = Math.max(...points);
  const span = max - min || 1;
  const w = 120;
  const h = 30;
  const path = points
    .map((v, i) => {
      const x = (i / (points.length - 1)) * w;
      const y = h - 3 - ((v - min) / span) * (h - 6);
      return `${i ? "L" : "M"}${x.toFixed(1)} ${y.toFixed(1)}`;
    })
    .join(" ");
  return (
    <svg className={`sparkline tone-${tone}`} viewBox={`0 0 ${w} ${h}`} preserveAspectRatio="none" aria-hidden="true">
      <path d={path} fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round" strokeLinecap="round" />
    </svg>
  );
}

/** Calls `handler` when a pointer-down happens outside `ref` (or Escape is pressed). */
export function useDismiss(ref, handler, active = true) {
  const handlerRef = useRef(handler);
  useEffect(() => {
    handlerRef.current = handler;
  }, [handler]);
  useEffect(() => {
    if (!active) return undefined;
    const onPointer = (event) => {
      if (ref.current && !ref.current.contains(event.target)) handlerRef.current();
    };
    const onKey = (event) => {
      if (event.key === "Escape") handlerRef.current();
    };
    document.addEventListener("pointerdown", onPointer);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("pointerdown", onPointer);
      document.removeEventListener("keydown", onKey);
    };
  }, [ref, active]);
}
