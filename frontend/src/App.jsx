import { lazy, useEffect, useState } from "react";
import { Navigate, Route, Routes, useNavigate, useParams } from "react-router-dom";
import Shell from "./Shell";
import { Brand, DroneMark, Icon } from "./ui";
import "./App.css";

const Dashboard = lazy(() => import("./Dashboard"));
const Missions = lazy(() => import("./Missions"));
const Fleet = lazy(() => import("./Fleet"));
const LiveMap = lazy(() => import("./LiveMap"));
const DroneDetails = lazy(() => import("./DroneDetails"));
const Alerts = lazy(() => import("./MiscPages").then((m) => ({ default: m.Alerts })));
const Analytics = lazy(() => import("./MiscPages").then((m) => ({ default: m.Analytics })));
const Settings = lazy(() => import("./MiscPages").then((m) => ({ default: m.Settings })));

/** Re-mounts the page when the drone changes so per-drone state starts clean. */
function DroneDetailsRoute() {
  const { droneId } = useParams();
  return <DroneDetails key={droneId} />;
}

const FEATURES = [
  { icon: "target", title: "Live Tracking", text: "Real-time drone location and telemetry" },
  { icon: "missions", title: "Mission Management", text: "Create · Track · Manage" },
  { icon: "bell", title: "Smart Alerts", text: "Notifications for critical events" },
  { icon: "shield", title: "Reliable Workflows", text: "Built with Temporal.io for fault tolerance" },
];

function GoogleMark() {
  return (
    <svg className="google-mark" width="19" height="19" viewBox="0 0 18 18" aria-hidden="true">
      <path fill="#4285F4" d="M17.64 9.2c0-.63-.06-1.23-.16-1.8H9v3.4h4.84a4.14 4.14 0 0 1-1.8 2.72v2.22h2.91c1.7-1.57 2.69-3.88 2.69-6.54z" />
      <path fill="#34A853" d="M9 18c2.43 0 4.47-.8 5.96-2.18l-2.91-2.22c-.8.54-1.84.86-3.05.86-2.35 0-4.34-1.58-5.05-3.71H.96v2.29A9 9 0 0 0 9 18z" />
      <path fill="#FBBC05" d="M3.95 10.75A5.4 5.4 0 0 1 3.67 9c0-.61.1-1.2.28-1.75V4.96H.96A9 9 0 0 0 0 9c0 1.45.35 2.82.96 4.04l2.99-2.29z" />
      <path fill="#EA4335" d="M9 3.54c1.32 0 2.5.45 3.44 1.34l2.58-2.58A8.65 8.65 0 0 0 9 0 9 9 0 0 0 .96 4.96l2.99 2.29C4.66 5.12 6.65 3.54 9 3.54z" />
    </svg>
  );
}

function App() {
  const navigate = useNavigate();
  const [authState, setAuthState] = useState(() => {
    return sessionStorage.getItem("aerosaga_session") === "active"
      ? "authenticated"
      : "unauthenticated";
  });
  const [oidcEnabled, setOidcEnabled] = useState(false);
  const [demoEnabled, setDemoEnabled] = useState(true);
  const [authError, setAuthError] = useState("");
  const [user, setUser] = useState(() => {
    return sessionStorage.getItem("aerosaga_session") === "active"
      ? { username: "demo-operator", displayName: "Demo Operator", role: "Operator" }
      : null;
  });
  const [email, setEmail] = useState("operator@aerosaga.demo");
  const [password, setPassword] = useState("demo-password");
  const [showPassword, setShowPassword] = useState(false);
  const [rememberMe, setRememberMe] = useState(true);
  const [loginBusy, setLoginBusy] = useState(false);

  useEffect(() => {
    let active = true;

    async function checkAuthentication() {
      try {
        const [userResponse, statusResponse] = await Promise.all([
          fetch("/api/auth/me", { credentials: "same-origin" }),
          fetch("/api/auth/status", { credentials: "same-origin" }),
        ]);
        if (userResponse.ok) {
          const currentUser = await userResponse.json();
          if (active && currentUser) {
            setUser(currentUser);
          }
        }
        if (statusResponse.ok) {
          const statusData = await statusResponse.json();
          if (active && statusData) {
            if (typeof statusData.oidcEnabled === "boolean") setOidcEnabled(statusData.oidcEnabled);
            if (typeof statusData.demoEnabled === "boolean") setDemoEnabled(statusData.demoEnabled);
          }
        }
      } catch {
        // Safe fallback in offline demo
      }
    }

    checkAuthentication();
    return () => {
      active = false;
    };
  }, []);

  function handleLogin() {
    window.location.assign("/oauth2/authorization/azure");
  }

  async function handleDemoLogin(event) {
    if (event) event.preventDefault();
    setAuthError("");
    setLoginBusy(true);
    const demoUser = {
      username: "demo-operator",
      displayName: "Demo Operator",
      email: email.trim() || "operator@aerosaga.demo",
      role: "Operator",
    };
    sessionStorage.setItem("aerosaga_session", "active");
    setUser(demoUser);
    setAuthState("authenticated");
    setLoginBusy(false);
    navigate("/");

    fetch("/api/auth/demo", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username: email.trim(), password }),
      credentials: "same-origin",
    }).catch(() => {});
  }

  function useDemoAccount() {
    setEmail("operator@aerosaga.demo");
    setPassword("demo-password");
    setAuthError("");
  }

  function handleGoogleSignIn() {
    setAuthError("");
    const demoUser = {
      username: "demo-operator",
      displayName: "Demo Operator",
      email: "operator@aerosaga.demo",
      role: "Operator",
    };
    sessionStorage.setItem("aerosaga_session", "active");
    setUser(demoUser);
    setAuthState("authenticated");
    navigate("/");
  }

  function handleForgotPassword() {
    setEmail("operator@aerosaga.demo");
    setPassword("demo-password");
    setAuthError("Demo credentials restored (operator@aerosaga.demo).");
  }

  async function handleLogout() {
    sessionStorage.removeItem("aerosaga_session");
    setUser(null);
    setAuthState("unauthenticated");
    navigate("/");
    try {
      await fetch("/logout", { method: "POST", credentials: "same-origin" });
    } catch {
      // Ignore in local demo
    }
  }

  if (authState === "checking") {
    return <main className="app-loading" role="status"><span className="spinner" /> Checking your sign-in…</main>;
  }

  if (authState === "authenticated") {
    return (
      <Routes>
        <Route element={<Shell currentUser={user} onLogout={handleLogout} />}>
          <Route index element={<Dashboard />} />
          <Route path="missions" element={<Missions />} />
          <Route path="fleet" element={<Fleet />} />
          <Route path="live-map" element={<LiveMap />} />
          <Route path="alerts" element={<Alerts />} />
          <Route path="analytics" element={<Analytics />} />
          <Route path="settings" element={<Settings currentUser={user} onLogout={handleLogout} />} />
          <Route path="drones/:droneId" element={<DroneDetailsRoute />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Route>
      </Routes>
    );
  }

  return (
    <main className="login-page">
      <div className="login-bg" aria-hidden="true" />

      <section className="login-hero">
        <Brand subtitle="Autonomous Drone Mission Control" />

        <div className="login-hero-copy">
          <h2>
            <span>Monitor.</span>
            <span>Coordinate.</span>
            <em>Deliver.</em>
          </h2>
          <p>
            Real-time drone fleet monitoring
            <br />
            powered by Temporal.io
          </p>
        </div>

        <ul className="login-features">
          {FEATURES.map((feature) => (
            <li key={feature.title}>
              <span><Icon name={feature.icon} size={24} strokeWidth={1.6} /></span>
              <strong>{feature.title}</strong>
              <small>{feature.text}</small>
            </li>
          ))}
        </ul>
      </section>

      <section className="login-panel">
        <div className="login-card">
          <div className="login-mobile-brand">
            <DroneMark size={38} />
            <strong>Aero<span>Saga</span></strong>
          </div>

          <div className="login-welcome">
            <p>Welcome to</p>
            <h1>AeroSaga</h1>
            <span>Sign in to access the drone mission control system</span>
          </div>

          {authError && (
            <div className="login-message login-message-error" role="alert">
              {authError}
            </div>
          )}

          {oidcEnabled ? (
            <button className="login-submit" type="button" onClick={handleLogin}>
              Sign in with Microsoft
              <Icon name="arrowRight" size={18} />
            </button>
          ) : demoEnabled ? (
            <form onSubmit={handleDemoLogin} noValidate>
              <div className="login-field">
                <label className="sr-only" htmlFor="demo-email">Email or Username</label>
                <Icon name="mail" size={19} />
                <input
                  id="demo-email"
                  type="text"
                  autoComplete="username"
                  placeholder="Email or Username"
                  value={email}
                  onChange={(event) => setEmail(event.target.value)}
                />
              </div>

              <div className="login-field">
                <label className="sr-only" htmlFor="demo-password">Password</label>
                <Icon name="lock" size={19} />
                <input
                  id="demo-password"
                  type={showPassword ? "text" : "password"}
                  autoComplete="current-password"
                  placeholder="Password"
                  value={password}
                  onChange={(event) => setPassword(event.target.value)}
                />
                <button
                  type="button"
                  className="login-eye"
                  onClick={() => setShowPassword((visible) => !visible)}
                  aria-label={showPassword ? "Hide password" : "Show password"}
                >
                  <Icon name={showPassword ? "eyeOff" : "eye"} size={19} />
                </button>
              </div>

              <div className="login-options">
                <label className="login-remember">
                  <input
                    type="checkbox"
                    checked={rememberMe}
                    onChange={(event) => setRememberMe(event.target.checked)}
                  />
                  <span>Remember me</span>
                </label>
                <button type="button" className="login-link" onClick={handleForgotPassword}>
                  Forgot password?
                </button>
              </div>

              <button className="login-submit" type="submit" disabled={loginBusy}>
                {loginBusy ? "Signing in..." : "Sign In"}
                <Icon name="arrowRight" size={18} />
              </button>

              <div className="login-or"><span /><small>OR</small><span /></div>
              <button
                type="button"
                className="login-secondary login-google"
                onClick={handleGoogleSignIn}
                title="Demo UI: no real Google OAuth is configured"
              >
                <GoogleMark />
                <span>Continue with Google</span>
                <small>DEMO</small>
              </button>
              <button type="button" className="login-secondary" onClick={useDemoAccount}>
                <Icon name="users" size={19} />
                Use Demo Account
              </button>
            </form>
          ) : (
            <div className="login-message login-message-config" role="status">
              Azure Entra ID is not configured. Mission APIs remain protected until an administrator configures the OIDC environment variables.
            </div>
          )}

          <footer className="login-footer">
            <span>AeroSaga</span>
            <i aria-hidden="true">v1.0</i>
            <span>Powered by Temporal.io</span>
          </footer>
        </div>
      </section>
    </main>
  );
}

export default App;
