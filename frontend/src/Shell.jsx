import { Component, Suspense, useEffect, useRef, useState } from "react";
import { NavLink, Outlet, useLocation, useNavigate } from "react-router-dom";
import { FleetDataProvider, useFleet } from "./fleetData";
import { Brand, Icon, Spinner, useDismiss } from "./ui";
import "./Shell.css";

const NAV_ITEMS = [
  { to: "/", label: "Dashboard", icon: "dashboard", end: true },
  { to: "/missions", label: "Missions", icon: "missions" },
  { to: "/fleet", label: "Fleet", icon: "fleet", match: (path) => path.startsWith("/fleet") || path.startsWith("/drones") },
  { to: "/live-map", label: "Live Map", icon: "pin" },
  { to: "/alerts", label: "Alerts", icon: "bell", badge: true },
  { to: "/analytics", label: "Analytics", icon: "chart" },
  { to: "/settings", label: "Settings", icon: "settings" },
];

function Clock() {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const id = window.setInterval(() => setNow(new Date()), 1000);
    return () => window.clearInterval(id);
  }, []);
  return (
    <div className="topbar-clock" aria-label="Local time">
      <strong>{now.toLocaleTimeString([], { hour12: false })}</strong>
      <small>
        {now.toLocaleDateString([], { weekday: "short", day: "2-digit", month: "short", year: "numeric" })}
      </small>
    </div>
  );
}

class RouteErrorBoundary extends Component {
  constructor(props) {
    super(props);
    this.state = { hasError: false, error: null };
  }

  static getDerivedStateFromError(error) {
    return { hasError: true, error };
  }

  componentDidCatch(error, errorInfo) {
    console.error("Route render error:", error, errorInfo);
  }

  render() {
    if (this.state.hasError) {
      return (
        <div style={{ padding: "40px 24px", textAlign: "center", maxWidth: "600px", margin: "0 auto" }}>
          <h2 style={{ fontSize: "20px", fontWeight: "700", marginBottom: "8px" }}>Unable to load view</h2>
          <p style={{ color: "#64748b", fontSize: "14px", marginBottom: "20px" }}>
            {this.state.error?.message || "An unexpected error occurred while rendering this page."}
          </p>
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => {
              this.setState({ hasError: false, error: null });
              window.location.reload();
            }}
          >
            Reload View
          </button>
        </div>
      );
    }
    return this.props.children;
  }
}

function ShellLayout({ currentUser, onLogout }) {
  const navigate = useNavigate();
  const location = useLocation();
  const {
    search,
    setSearch,
    missionSearch,
    setMissionSearch,
    alertCount,
    webSocketLive,
    webSocketStatus,
    apiError,
  } = useFleet();
  const [menuOpen, setMenuOpen] = useState(false);
  const [navOpen, setNavOpen] = useState(false);
  const userMenuRef = useRef(null);

  useDismiss(userMenuRef, () => setMenuOpen(false), menuOpen);

  const operatorName = currentUser?.displayName || currentUser?.username || "Veera Shivakumar";
  const operatorRole = "Operator";
  const initials = operatorName
    .split(/\s+/)
    .map((part) => part.charAt(0))
    .join("")
    .slice(0, 2)
    .toUpperCase() || "VS";

  const onMissionsPage = location.pathname.startsWith("/missions");
  const searchValue = onMissionsPage ? missionSearch : search;
  const setSearchValue = onMissionsPage ? setMissionSearch : setSearch;

  const displayAlertCount = alertCount > 0 ? alertCount : 0;

  const systemState = apiError
    ? { tone: "danger", title: "API unavailable", detail: "Fleet data could not be loaded" }
    : webSocketLive
      ? { tone: "success", title: "System Online", detail: "All systems operational" }
      : { tone: "warning", title: "Connecting…", detail: webSocketStatus };

  return (
    <div className="shell">
      <a className="skip-link" href="#main-content">Skip to content</a>

      <aside className={`sidebar ${navOpen ? "open" : ""}`} aria-label="Primary">
        <div className="sidebar-brand">
          <Brand />
          <button
            type="button"
            className="sidebar-close"
            onClick={() => setNavOpen(false)}
            aria-label="Close navigation"
          >
            <Icon name="close" />
          </button>
        </div>

        <nav className="sidebar-nav">
          {NAV_ITEMS.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              end={item.end}
              onClick={() => setNavOpen(false)}
              className={({ isActive }) =>
                "sidebar-link" + ((item.match ? item.match(location.pathname) : isActive) ? " active" : "")
              }
            >
              <Icon name={item.icon} size={20} />
              <span>{item.label}</span>
              {item.badge && displayAlertCount > 0 && (
                <b className="sidebar-badge" aria-label={`${displayAlertCount} alerts`}>{displayAlertCount}</b>
              )}
            </NavLink>
          ))}
        </nav>

        <div className={`sidebar-status tone-${systemState.tone}`} role="status">
          <i aria-hidden="true" />
          <div>
            <strong>{systemState.title}</strong>
            <small>{systemState.detail}</small>
          </div>
        </div>
      </aside>
      {navOpen && <button type="button" className="scrim" aria-label="Close navigation" onClick={() => setNavOpen(false)} />}

      <div className="shell-main">
        <header className="topbar">
          <button
            type="button"
            className="topbar-menu"
            onClick={() => setNavOpen(true)}
            aria-label="Open navigation"
          >
            <Icon name="menu" size={22} />
          </button>

          <label className="topbar-search">
            <Icon name="search" size={18} />
            <input
              type="search"
              aria-label={onMissionsPage ? "Search missions" : "Search drones"}
              placeholder="Search drone, mission or location…"
              value={searchValue}
              onChange={(event) => setSearchValue(event.target.value)}
            />
          </label>

          <div className="topbar-right">
            <button
              type="button"
              className="topbar-bell"
              onClick={() => navigate("/alerts")}
              aria-label={`${displayAlertCount} active alerts`}
            >
              <Icon name="bell" size={21} />
              {displayAlertCount > 0 && <b>{displayAlertCount}</b>}
            </button>

            <div className="user-menu" ref={userMenuRef}>
              <button
                type="button"
                className="user-chip"
                onClick={() => setMenuOpen((open) => !open)}
                aria-haspopup="menu"
                aria-expanded={menuOpen}
              >
                <span className="user-avatar">{initials}</span>
                <span className="user-meta">
                  <strong>{operatorName}</strong>
                  <small>{operatorRole}</small>
                </span>
                <Icon name="chevronDown" size={14} />
              </button>
              {menuOpen && (
                <div className="user-popover" role="menu">
                  <button type="button" role="menuitem" onClick={() => { setMenuOpen(false); navigate("/settings"); }}>
                    <Icon name="settings" size={16} /> Settings
                  </button>
                  <button type="button" role="menuitem" onClick={() => { setMenuOpen(false); onLogout(); }}>
                    <Icon name="logout" size={16} /> Sign out
                  </button>
                </div>
              )}
            </div>

            <Clock />
          </div>
        </header>

        <main
          className={`content${location.pathname === "/live-map" ? " content-live-map" : ""}`}
          id="main-content"
        >
          <RouteErrorBoundary>
            <Suspense fallback={<Spinner label="Loading…" />}>
              <Outlet />
            </Suspense>
          </RouteErrorBoundary>
        </main>
      </div>
    </div>
  );
}

export default function Shell(props) {
  return (
    <FleetDataProvider>
      <ShellLayout {...props} />
    </FleetDataProvider>
  );
}
