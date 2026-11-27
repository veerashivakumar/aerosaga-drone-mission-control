# AeroSaga Project Audit

## Starting State

- Repository: `akhilareddy1010/temporal.io-drone-mission-control`
- Canonical branch: `main`
- Starting commit: `b947297` - Complete mission recovery and secure access
- Origin status at audit start: `main` matched `origin/main`
- Working tree at audit start: clean

## Architecture

- Spring Boot REST API and security layer
- H2 file/in-memory persistence
- Temporal Java SDK workflows and retryable activities
- STOMP/SockJS WebSocket mission and telemetry events
- React/Vite dashboard with Cesium fleet mapping
- Azure Entra ID OIDC authentication for protected operator operations

## Implemented Features

- 50-drone fleet inventory and individual drone details
- Telemetry submission and persistence
- API-key-protected telemetry writes
- Mission create, list, search, status filter, details and workflow state
- Normal and storm Temporal workflows
- Reconnection, timeout, cancellation and abort handling
- Persisted mission failure codes
- Persisted recovery outcomes (`NONE`, `SUCCEEDED`, or `FAILED`) and diagnostics
- Independent operator Return-to-Base workflow signal
- STOMP/SockJS live status and telemetry updates
- Login, protected dashboard, mission controls and Cesium map

## Mission Lifecycle

`PENDING` -> `IN_PROGRESS` -> `COMPLETED`\
Storm recovery: `IN_PROGRESS` -> `PAUSED` -> `WAITING_FOR_RECONNECTION` -> `IN_PROGRESS` or `RETURNING_TO_BASE` -> terminal state\
Operator actions:

- Abort ends an active mission as `ABORTED` after return handling.
- Cancel ends an active mission as `CANCELLED`.
- Return-to-Base sends a separate Temporal signal and does not reuse abort semantics.

## API Summary

- `GET /api/drones`
- `GET /api/drones/{droneId}`
- `POST /api/telemetry`
- `GET /api/missions`
- `GET /api/missions/{missionId}`
- `POST /api/missions`
- `PUT /api/missions/{missionId}/storm`
- `PUT /api/missions/{missionId}/abort`
- `PUT /api/missions/{missionId}/return-to-base`
- `PUT /api/missions/{missionId}/cancel`
- `GET /api/missions/{missionId}/workflow-state`
- `GET /api/auth/status`
- `GET /api/auth/me`
- `GET /api/auth/csrf`

## Security

OIDC authentication is fail-closed unless explicitly enabled. Mission operations require the configured operator role. Telemetry writes require the shared API key. Browser mutating requests use CSRF protection. Session cookies use secure and SameSite settings controlled by configuration.

## Verified Commands

```powershell
.\mvnw.cmd clean test
cd frontend
npm.cmd test
npm.cmd run lint
npm.cmd run build
```

## Testing Results

- Backend: clean Maven suite passed, including context, security, controller, workflow, replay, recovery and low-battery compensation tests.
- Frontend: Vitest passed.
- Frontend lint passed.
- Frontend production build passed.
- Live Azure OIDC, external Temporal deployment and remote browser integration were not claimable without credentials/services.

## Remaining Limitations

- Live Azure Entra credentials are deployment-specific and not available to the repository tests.
- A Docker Compose file is not part of the verified baseline; Temporal remains started with the documented `temporal server start-dev` command.
- Large Cesium bundle output may generate a Vite chunk-size advisory.

