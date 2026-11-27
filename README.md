# AeroSaga – Autonomous Drone Mission Control Platform

![Java](https://img.shields.io/badge/Java-21-orange.svg)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.1-brightgreen.svg)
![Temporal.io](https://img.shields.io/badge/Temporal.io-1.40.0-blue.svg)
![React](https://img.shields.io/badge/React-18-blueviolet.svg)
![CesiumJS](https://img.shields.io/badge/CesiumJS-3D%20Globe-informational.svg)
![License](https://img.shields.io/badge/License-MIT-lightgrey.svg)

AeroSaga is an enterprise-grade autonomous drone fleet mission control and telemetry orchestration platform. It leverages **Temporal.io** for durable workflow execution and fault-tolerant compensation sagas, a **Spring Boot** backend with WebSocket streaming, and a modern **React + CesiumJS 3D geospatial dashboard** for real-time fleet visualization and operator command dispatching.

---

## 🚁 Key Features

### 1. Durable Mission Workflows (Temporal.io)
- **Stateful Workflow Orchestration:** Manages multi-stage autonomous missions including pre-flight verification, takeoff, waypoint navigation, package delivery, and return-to-base (RTB).
- **Failure Compensation & Sagas:** Automatic recovery when low battery, adverse weather, or communication dropouts occur.
- **Dynamic Signal Handling:** Operators can intervene in real-time via Temporal signals:
  - `requestReturnToBase`: Safely redirects drones back to launch coordinates.
  - `droneWentOffline` / `droneReconnected`: Gracefully suspends missions for reconnection timeout before triggering automated RTB compensation.
  - `emergencyAbort`: Halts delivery activities and initiates emergency procedures.
  - `cancelMission`: Aborts planned waypoints safely.

### 2. Fleet Telemetry & Simulation Engine
- **50-Drone Fleet Management:** Supports live tracking of 50 autonomous drones with unique telemetry streams, battery drain curves, and speed profiles.
- **Mission-Aware Local Simulator:** Built-in physics and route simulator with automatic coordinate interpolation, dynamic altitude adjustments, and battery discharge tracking.
- **WebSocket Telemetry Broadcasting:** Low-latency STOMP/SockJS publishing of live GPS coordinates, altitude, heading, speed, and health metrics to connected client dashboards.
- **Stale Telemetry Detection:** Real-time watchdog monitoring telemetry heartbeats to flag offline or lost assets.

### 3. Interactive 3D Geospatial Dashboard
- **CesiumJS 3D Earth Globe:** Real-time 3D rendering of drone positions, flight trajectories, waypoints, geofences, and restricted airspace zones.
- **Mission Lifecycle Tracking:** Interactive mission details with live status indicators, step progression, and recovery diagnostics.
- **Operator Command Console:** Launch missions, inject simulated storm conditions, command immediate return-to-base, or trigger emergency stops directly from the browser UI.

### 4. Enterprise Security & Access Control
- **Session-Protected REST & WebSocket Endpoints:** Full CSRF protection and HTTP-only session cookies.
- **Dual Authentication Modes:**
  - Built-in Operator Demo Session for local development and rapid evaluation.
  - Production-ready Azure Entra ID OpenID Connect (OIDC) integration with role-based access control (RBAC).

---

## 🏛️ System Architecture

```mermaid
flowchart TD
    subgraph UI ["Operator Frontend (React 18 + CesiumJS)"]
        Dashboard["Fleet Dashboard & Metrics"]
        CesiumMap["3D Geospatial Cesium Map"]
        Console["Mission Command Console"]
    end

    subgraph Backend ["Backend API & Services (Spring Boot 4 / Java 21)"]
        Sec["Security & CSRF Layer"]
        RestAPI["REST Controllers (Missions, Drones, Telemetry)"]
        StateSvc["Mission State & Fleet Service"]
        SimSvc["Simulation & Battery Engine"]
        WS["WebSocket / STOMP Event Broker"]
        DB[("H2 Database Persistence")]
    end

    subgraph Orchestration ["Workflow Engine (Temporal.io)"]
        TempServer["Temporal Server (gRPC localhost:7233)"]
        TempWorker["Temporal Worker & Poller"]
        Workflows["DroneMissionWorkflow (Sagas & Retries)"]
        Activities["DroneActivities (Takeoff, Navigate, Delivery, RTB)"]
    end

    UI <-->|HTTPS / REST| RestAPI
    UI <-->|WebSocket STOMP| WS
    RestAPI --> StateSvc
    RestAPI --> SimSvc
    StateSvc <--> DB
    SimSvc --> WS
    StateSvc <-->|gRPC Stubs| TempServer
    TempServer <--> TempWorker
    TempWorker --> Workflows
    Workflows --> Activities
    Activities --> StateSvc
```

---

## 🛠️ Technology Stack

| Layer | Technologies |
| :--- | :--- |
| **Backend** | Java 21, Spring Boot 4.1.1, Spring Security, Spring Data JPA, H2 Database |
| **Workflow Engine** | Temporal.io Java SDK 1.40.0, TestWorkflowEnvironment, Workflow Replay |
| **Streaming** | Spring WebSocket, STOMP protocol, SockJS |
| **Frontend** | React 18, Vite, CesiumJS, Vanilla CSS, Lucide Icons |
| **DevOps & Tooling** | Docker, Docker Compose, Maven Wrapper (`mvnw`), Temporal CLI |

---

## 📸 Platform Highlights

| Component | Description | Asset Preview |
| :--- | :--- | :--- |
| **Fleet Asset Tracking** | High-fidelity 3D drone positioning on global terrain maps | `frontend/public/assets/map-satellite.jpg` |
| **Mission Control Console** | Real-time status monitoring, battery alerts, and storm mode | `frontend/public/assets/login-bg-drone.jpg` |
| **Autonomous Flight Path** | Dynamic waypoint rendering with geofence restriction alerts | `frontend/public/assets/drone-flying.jpg` |

---

## 🚀 Quickstart Guide

### Prerequisites
- **Java 21 JDK** installed and added to `PATH`
- **Node.js 18+ & npm** installed
- **Temporal Server**: Either via Docker Compose or Temporal CLI

---

### Step 1: Start Temporal Server

#### Option A: Using Docker Compose
```powershell
docker compose up -d
```

#### Option B: Using Temporal CLI
```powershell
temporal server start-dev --ip 127.0.0.1 --ui-ip 127.0.0.1 --port 7233 --ui-port 8233
```
* Temporal Web UI: [http://localhost:8233](http://localhost:8233)
* Temporal gRPC Target: `localhost:7233`

---

### Step 2: Start the Spring Boot Backend

From the project root directory:

```powershell
# On Windows PowerShell
.\mvnw.cmd spring-boot:run

# On Linux/macOS
./mvnw spring-boot:run
```

* Backend REST & WebSocket Base URL: [http://localhost:8080](http://localhost:8080)
* Default Demo Operator Login:
  - **Username:** `operator@aerosaga.demo`
  - **Password:** `demo-password`

---

### Step 3: Start the React + CesiumJS Frontend

From the `frontend` directory:

```powershell
cd frontend
npm install
npm run dev
```

* Frontend Application URL: [http://localhost:5173](http://localhost:5173)

---

## 🧪 Testing & Verification

The backend includes a comprehensive automated test suite with **70 tests**, including unit tests, controller security tests, Temporal workflow replay tests, and end-to-end mission simulation tests.

```powershell
# Run the complete test suite
.\mvnw.cmd test
```

Test coverage includes:
- `DroneMissionWorkflowTest`: Verifies normal package delivery, activity retry backoffs, and successful return-to-base.
- `LowBatteryCompensationIntegrationTests`: Verifies automatic flight diversion when battery levels breach critical thresholds.
- `RealTemporalMissionIntegrationTests`: Validates live worker polling and end-to-end Temporal execution.
- `AuthenticationSecurityTests`: Verifies CSRF protection and role-based access restrictions.

---

## 👨‍💻 My Role & Key Contributions

As a **Core Backend & Temporal Workflow Engineer** on the AeroSaga project:

1. **Temporal Workflow Architecture:**
   - Architected durable multi-step workflows (`DroneMissionWorkflow`, `NormalDeliveryWorkflow`) using the Temporal Java SDK.
   - Designed failure handling, exponential retry policies, and saga compensation routines to guarantee safe return-to-base on activity failures.
2. **Signal & Operator Intervention Engine:**
   - Implemented real-time signal listeners for asynchronous operator commands (`return-to-base`, `emergency-abort`, `cancel`, `droneWentOffline`, `droneReconnected`).
3. **Telemetry & Real-Time Broadcasting:**
   - Built the WebSocket STOMP integration to broadcast live drone positions, speed, altitude, and status updates to the client.
   - Developed the drone simulation service with realistic battery discharge and route calculations.
4. **Security & API Hardening:**
   - Built authenticated REST controllers, CSRF token handling, and fail-closed security configuration.
5. **Testing & Quality Assurance:**
   - Implemented the 70-test automated verification suite, including workflow replay tests to guard against non-deterministic execution changes.

---

## 🤝 Project Acknowledgements

AeroSaga was developed as an internship project under **Infotact Solutions**.

- **Team Leader:** Akhila Reddy
- **Team Members & Collaborators:**
  - Shiva Kumar (Temporal Workflow Architecture, Core Backend & Telemetry Integration)
  - Elakkiya (Frontend Architecture & UI Components)
  - Abhishek Bagad (Fleet Asset & Mission Specifications)

---

## 📄 License

This project is licensed under the [MIT License](LICENSE).
