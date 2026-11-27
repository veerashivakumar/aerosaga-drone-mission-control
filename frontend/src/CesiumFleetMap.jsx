import { useEffect, useRef, useState, useCallback } from "react";
import {
  Viewer,
  Cartesian2,
  Cartesian3,
  Color,
  UrlTemplateImageryProvider,
  EllipsoidTerrainProvider,
  ScreenSpaceEventHandler,
  ScreenSpaceEventType,
  VerticalOrigin,
  PolylineDashMaterialProperty,
  PolygonHierarchy,
  SingleTileImageryProvider,
  Rectangle,
  CallbackProperty,
} from "cesium";

import { Icon } from "./ui";
import { formatBattery, roundNumber, BASE_LOCATION } from "./fleetData";
import "cesium/Build/Cesium/Widgets/widgets.css";
import "./CesiumFleetMap.css";

export const BASE = BASE_LOCATION;

export const RESTRICTED_ZONES = [
  {
    id: "zone-alpha",
    name: "Restricted Zone",
    coordinates: [
      { lon: 78.498, lat: 17.425 },
      { lon: 78.528, lat: 17.416 },
      { lon: 78.540, lat: 17.399 },
      { lon: 78.520, lat: 17.389 },
      { lon: 78.502, lat: 17.396 },
      { lon: 78.488, lat: 17.412 },
    ],
    center: { lon: 78.514, lat: 17.413 },
  },
];

// Helper to derive destination coordinates when waypoints are missing or during flight
export function getDerivedDestinationCoords(drone) {
  if (Array.isArray(drone?.waypoints) && drone.waypoints.length > 0) {
    const wp = drone.waypoints[0];
    return {
      lon: Number(wp.lon ?? wp.longitude),
      lat: Number(wp.lat ?? wp.latitude),
      name: wp.name || drone.missionDestination || "Destination",
    };
  }
  const missionKey = String(drone?.currentMission || drone?.missionDestination || drone?.id || "DRONE-001");
  let hash = 0;
  for (let i = 0; i < missionKey.length; i++) {
    hash = (hash << 5) - hash + missionKey.charCodeAt(i);
    hash |= 0;
  }
  const angle = ((Math.abs(hash) % 360) * Math.PI) / 180.0;
  const distance = 5000 + ((Math.abs(hash >> 8) % 7) * 500); // 5.0 km to 8.0 km across Hyderabad!
  const north = Math.cos(angle) * distance;
  const east = Math.sin(angle) * distance;
  const METERS_PER_DEGREE = 111320.0;
  const lat = BASE_LOCATION.latitude + north / METERS_PER_DEGREE;
  const lon = BASE_LOCATION.longitude + east / (METERS_PER_DEGREE * Math.cos((BASE_LOCATION.latitude * Math.PI) / 180.0));
  return { lon, lat, name: drone?.missionDestination || "Delivery Destination" };
}

// Helper to format short IDs: "DRONE-001" -> "D-01"
export function formatShortId(droneId) {
  if (!droneId) return "D-??";
  const str = String(droneId).trim();
  const match = str.match(/DRONE-0*(\d+)/i);
  if (match) {
    const num = parseInt(match[1], 10);
    return `D-${String(num).padStart(2, "0")}`;
  }
  return str;
}

// In-memory cache for generated marker textures to avoid redraw overhead
const markerImageCache = new Map();

// Generate high-resolution 3x supersampled textures so drone name tags and badges are 100% RAZOR SHARP with zero blur
export function getDroneMarkerImage({ shortId, statusText, color, showPill = true }) {
  const cacheKey = `${shortId}_${statusText}_${color}_${showPill}`;
  if (markerImageCache.has(cacheKey)) {
    return markerImageCache.get(cacheKey);
  }

  // Fallback for non-browser / headless test environments
  if (typeof document === "undefined" || !document.createElement) {
    return createDroneMarkerSvgFallback({ shortId, statusText, color, showPill });
  }

  const scale = 3; // 3x retina supersampling gives crystal-clear, zero-blur text in WebGL
  const baseW = showPill ? 186 : 56;
  const baseH = 56;

  const canvas = document.createElement("canvas");
  canvas.width = baseW * scale;
  canvas.height = baseH * scale;
  const ctx = canvas.getContext("2d");
  if (!ctx) {
    return createDroneMarkerSvgFallback({ shortId, statusText, color, showPill });
  }

  ctx.scale(scale, scale);

  const circleX = 28;
  const circleY = 28;
  const r = 18;

  if (showPill) {
    // 1. Rectangular pill body
    const pillX = 36;
    const pillY = 9;
    const pillW = 144;
    const pillH = 38;
    const pillR = 10;

    ctx.save();
    ctx.shadowColor = "rgba(0, 0, 0, 0.45)";
    ctx.shadowBlur = 6;
    ctx.shadowOffsetY = 2;

    ctx.beginPath();
    ctx.roundRect(pillX, pillY, pillW, pillH, pillR);
    ctx.fillStyle = "rgba(9, 24, 42, 0.94)";
    ctx.fill();
    ctx.lineWidth = 2;
    ctx.strokeStyle = color;
    ctx.stroke();
    ctx.restore();

    // Text: Short ID (e.g. D-01) - pure white, crisp bold font
    ctx.fillStyle = "#ffffff";
    ctx.font = "800 13px system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif";
    ctx.textBaseline = "middle";
    ctx.fillText(shortId, 58, 22);

    // Text: Status (e.g. Online | 88%) - vibrant status color
    ctx.fillStyle = color;
    ctx.font = "700 11px system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif";
    ctx.fillText(statusText, 58, 36);
  }

  // 2. Circular drone badge
  ctx.save();
  ctx.shadowColor = "rgba(0, 0, 0, 0.4)";
  ctx.shadowBlur = 5;
  ctx.shadowOffsetY = 2;

  ctx.beginPath();
  ctx.arc(circleX, circleY, r, 0, Math.PI * 2);
  ctx.fillStyle = "#081424";
  ctx.fill();
  ctx.lineWidth = 2.8;
  ctx.strokeStyle = color;
  ctx.stroke();
  ctx.restore();

  // 3. Drone silhouette icon inside badge
  ctx.save();
  ctx.strokeStyle = color;
  ctx.fillStyle = color;
  ctx.lineWidth = 2.2;
  ctx.lineCap = "round";
  ctx.lineJoin = "round";

  // Center hub
  ctx.beginPath();
  ctx.arc(28, 26, 3, 0, Math.PI * 2);
  ctx.fill();

  // Main horizontal arm
  ctx.beginPath();
  ctx.moveTo(21, 24);
  ctx.lineTo(35, 24);
  ctx.stroke();

  // Rotor stalks
  ctx.beginPath();
  ctx.moveTo(22, 24);
  ctx.lineTo(22, 20);
  ctx.moveTo(34, 24);
  ctx.lineTo(34, 20);
  ctx.stroke();

  // Rotor blades
  ctx.beginPath();
  ctx.moveTo(19, 20);
  ctx.lineTo(25, 20);
  ctx.moveTo(31, 20);
  ctx.lineTo(37, 20);
  ctx.stroke();

  // Rotor blade centers
  ctx.beginPath();
  ctx.arc(22, 20, 1.8, 0, Math.PI * 2);
  ctx.arc(34, 20, 1.8, 0, Math.PI * 2);
  ctx.fill();

  // Landing skids
  ctx.beginPath();
  ctx.moveTo(23, 27);
  ctx.lineTo(24, 32);
  ctx.lineTo(32, 32);
  ctx.lineTo(33, 27);
  ctx.stroke();

  ctx.restore();

  const dataUrl = canvas.toDataURL("image/png");
  markerImageCache.set(cacheKey, dataUrl);
  return dataUrl;
}

function createDroneMarkerSvgFallback({ shortId, statusText, color, showPill = true }) {
  const width = showPill ? 186 : 56;
  const height = 56;
  const circleX = 28;
  const circleY = 28;
  const r = 18;

  const dronePath = `
    <path d="M21 24h14M23 24v-3M33 24v-3M20 20h6M30 20h6M22 28l2 4h8l2-4" fill="none" stroke="${color}" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/>
    <circle cx="28" cy="26" r="3.2" fill="${color}"/>
    <circle cx="21" cy="20" r="2.2" fill="${color}"/>
    <circle cx="35" cy="20" r="2.2" fill="${color}"/>
  `;

  if (!showPill) {
    return "data:image/svg+xml;utf8," + encodeURIComponent(`
      <svg xmlns="http://www.w3.org/2000/svg" width="${width * 2}" height="${height * 2}" viewBox="0 0 ${width} ${height}">
        <circle cx="${circleX}" cy="${circleY}" r="${r}" fill="#081424" stroke="${color}" stroke-width="2.8"/>
        ${dronePath}
      </svg>
    `);
  }

  return "data:image/svg+xml;utf8," + encodeURIComponent(`
    <svg xmlns="http://www.w3.org/2000/svg" width="${width * 2}" height="${height * 2}" viewBox="0 0 ${width} ${height}">
      <rect x="36" y="9" width="144" height="38" rx="10" fill="#09182a" stroke="${color}" stroke-width="2"/>
      <circle cx="${circleX}" cy="${circleY}" r="${r}" fill="#081424" stroke="${color}" stroke-width="3"/>
      ${dronePath}
      <text x="58" y="24" fill="#ffffff" font-family="system-ui, -apple-system, sans-serif" font-weight="800" font-size="13">${shortId}</text>
      <text x="58" y="38" fill="${color}" font-family="system-ui, -apple-system, sans-serif" font-weight="700" font-size="11">${statusText}</text>
    </svg>
  `);
}

export function getDepotMarkerImage(color = "#10b981") {
  const cacheKey = `depot_drone_v2_${color}`;
  if (markerImageCache.has(cacheKey)) {
    return markerImageCache.get(cacheKey);
  }

  if (typeof document === "undefined" || !document.createElement) {
    return createDepotMarkerSvg(color);
  }

  const scale = 3;
  const canvas = document.createElement("canvas");
  canvas.width = 24 * scale;
  canvas.height = 24 * scale;
  const ctx = canvas.getContext("2d");
  if (!ctx) {
    return createDepotMarkerSvg(color);
  }

  ctx.scale(scale, scale);

  // Circular dark glass pod
  ctx.beginPath();
  ctx.arc(12, 12, 10, 0, Math.PI * 2);
  ctx.fillStyle = "rgba(7, 18, 33, 0.92)";
  ctx.fill();
  ctx.lineWidth = 1.6;
  ctx.strokeStyle = color;
  ctx.stroke();

  // Quadcopter drone glyph in the center
  ctx.save();
  ctx.strokeStyle = color;
  ctx.fillStyle = color;
  ctx.lineWidth = 1.3;
  ctx.lineCap = "round";

  // Center hub
  ctx.beginPath();
  ctx.arc(12, 12, 2.2, 0, Math.PI * 2);
  ctx.fill();

  // 4 diagonal rotor arms (X-frame)
  ctx.beginPath();
  ctx.moveTo(8.5, 8.5);
  ctx.lineTo(15.5, 15.5);
  ctx.moveTo(15.5, 8.5);
  ctx.lineTo(8.5, 15.5);
  ctx.stroke();

  // 4 rotor discs at arm tips
  ctx.beginPath();
  ctx.arc(8.5, 8.5, 1.4, 0, Math.PI * 2);
  ctx.arc(15.5, 8.5, 1.4, 0, Math.PI * 2);
  ctx.arc(8.5, 15.5, 1.4, 0, Math.PI * 2);
  ctx.arc(15.5, 15.5, 1.4, 0, Math.PI * 2);
  ctx.fill();

  ctx.restore();

  const dataUrl = canvas.toDataURL("image/png");
  markerImageCache.set(cacheKey, dataUrl);
  return dataUrl;
}

function createDepotMarkerSvg(color) {
  return "data:image/svg+xml;utf8," + encodeURIComponent(`
    <svg xmlns="http://www.w3.org/2000/svg" width="48" height="48" viewBox="0 0 24 24">
      <circle cx="12" cy="12" r="10" fill="#071221" stroke="${color}" stroke-width="1.6"/>
      <circle cx="12" cy="12" r="2.2" fill="${color}"/>
      <line x1="8.5" y1="8.5" x2="15.5" y2="15.5" stroke="${color}" stroke-width="1.3" stroke-linecap="round"/>
      <line x1="15.5" y1="8.5" x2="8.5" y2="15.5" stroke="${color}" stroke-width="1.3" stroke-linecap="round"/>
      <circle cx="8.5" cy="8.5" r="1.4" fill="${color}"/>
      <circle cx="15.5" cy="8.5" r="1.4" fill="${color}"/>
      <circle cx="8.5" cy="15.5" r="1.4" fill="${color}"/>
      <circle cx="15.5" cy="15.5" r="1.4" fill="${color}"/>
    </svg>
  `);
}

export function getWaypointMarkerImage(color) {
  const cacheKey = `wp_${color}`;
  if (markerImageCache.has(cacheKey)) {
    return markerImageCache.get(cacheKey);
  }

  if (typeof document === "undefined" || !document.createElement) {
    return "data:image/svg+xml;utf8," + encodeURIComponent(`
      <svg xmlns="http://www.w3.org/2000/svg" width="44" height="44" viewBox="0 0 22 22">
        <circle cx="11" cy="11" r="8.5" fill="#ffffff" stroke="${color}" stroke-width="3"/>
      </svg>
    `);
  }

  const scale = 3;
  const canvas = document.createElement("canvas");
  canvas.width = 22 * scale;
  canvas.height = 22 * scale;
  const ctx = canvas.getContext("2d");
  ctx.scale(scale, scale);

  ctx.beginPath();
  ctx.arc(11, 11, 7.5, 0, Math.PI * 2);
  ctx.fillStyle = "#ffffff";
  ctx.fill();
  ctx.lineWidth = 2.8;
  ctx.strokeStyle = color;
  ctx.stroke();

  const dataUrl = canvas.toDataURL("image/png");
  markerImageCache.set(cacheKey, dataUrl);
  return dataUrl;
}

export function getHomeBaseMarkerImage() {
  const cacheKey = "home_base_v3";
  if (markerImageCache.has(cacheKey)) {
    return markerImageCache.get(cacheKey);
  }

  if (typeof document === "undefined" || !document.createElement) {
    return createHomeBaseSvg();
  }

  const scale = 3;
  const canvas = document.createElement("canvas");
  canvas.width = 98 * scale;
  canvas.height = 26 * scale;
  const ctx = canvas.getContext("2d");
  if (!ctx) {
    return createHomeBaseSvg();
  }
  ctx.scale(scale, scale);

  // Background pill: sleek, compact high-tech badge
  ctx.save();
  ctx.shadowColor = "rgba(0, 0, 0, 0.45)";
  ctx.shadowBlur = 4;
  ctx.shadowOffsetY = 1.5;
  ctx.beginPath();
  ctx.roundRect(1.5, 1.5, 95, 23, 6);
  ctx.fillStyle = "rgba(10, 25, 47, 0.92)";
  ctx.fill();
  ctx.lineWidth = 1.5;
  ctx.strokeStyle = "#38bdf8";
  ctx.stroke();
  ctx.restore();

  // Circle H Badge
  ctx.beginPath();
  ctx.arc(13, 13, 7.5, 0, Math.PI * 2);
  ctx.fillStyle = "#1d4ed8";
  ctx.fill();
  ctx.lineWidth = 1.4;
  ctx.strokeStyle = "#60a5fa";
  ctx.stroke();

  ctx.fillStyle = "#ffffff";
  ctx.font = "900 9.5px system-ui, -apple-system, sans-serif";
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.fillText("H", 13, 13.5);

  // Crisp label text: "HYD BASE"
  ctx.textAlign = "left";
  ctx.fillStyle = "#ffffff";
  ctx.font = "800 10.5px system-ui, -apple-system, sans-serif";
  ctx.fillText("HYD BASE", 26, 13.5);

  // Cyan status beacon dot
  ctx.beginPath();
  ctx.arc(88, 13, 2.5, 0, Math.PI * 2);
  ctx.fillStyle = "#38bdf8";
  ctx.fill();

  const dataUrl = canvas.toDataURL("image/png");
  markerImageCache.set(cacheKey, dataUrl);
  return dataUrl;
}

export function getRestrictedZoneBadgeImage() {
  const cacheKey = "restricted_zone";
  if (markerImageCache.has(cacheKey)) {
    return markerImageCache.get(cacheKey);
  }

  if (typeof document === "undefined" || !document.createElement) {
    return createRestrictedZoneBadgeSvg();
  }

  const scale = 3;
  const canvas = document.createElement("canvas");
  canvas.width = 166 * scale;
  canvas.height = 42 * scale;
  const ctx = canvas.getContext("2d");
  ctx.scale(scale, scale);

  // Red warning pill
  ctx.beginPath();
  ctx.roundRect(2, 2, 162, 38, 10);
  ctx.fillStyle = "rgba(127, 29, 29, 0.95)";
  ctx.fill();
  ctx.lineWidth = 2;
  ctx.strokeStyle = "#ef4444";
  ctx.stroke();

  // Warning triangle icon
  ctx.beginPath();
  ctx.moveTo(26, 10);
  ctx.lineTo(37, 29);
  ctx.lineTo(15, 29);
  ctx.closePath();
  ctx.fillStyle = "#ffffff";
  ctx.fill();

  ctx.beginPath();
  ctx.moveTo(26, 13);
  ctx.lineTo(34, 27);
  ctx.lineTo(18, 27);
  ctx.closePath();
  ctx.fillStyle = "#7f1d1d";
  ctx.fill();

  ctx.beginPath();
  ctx.moveTo(26, 17);
  ctx.lineTo(26, 22);
  ctx.lineWidth = 2.2;
  ctx.lineCap = "round";
  ctx.strokeStyle = "#ffffff";
  ctx.stroke();

  ctx.beginPath();
  ctx.arc(26, 25, 1.2, 0, Math.PI * 2);
  ctx.fillStyle = "#ffffff";
  ctx.fill();

  // Label text
  ctx.fillStyle = "#ffffff";
  ctx.font = "800 13px system-ui, -apple-system, sans-serif";
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.fillText("Restricted Zone", 96, 22);

  const dataUrl = canvas.toDataURL("image/png");
  markerImageCache.set(cacheKey, dataUrl);
  return dataUrl;
}

function createHomeBaseSvg() {
  return "data:image/svg+xml;utf8," + encodeURIComponent(`
    <svg xmlns="http://www.w3.org/2000/svg" width="196" height="52" viewBox="0 0 98 26">
      <rect x="1.5" y="1.5" width="95" height="23" rx="6" fill="#0a192f" fill-opacity="0.92" stroke="#38bdf8" stroke-width="1.5"/>
      <circle cx="13" cy="13" r="7.5" fill="#1d4ed8" stroke="#60a5fa" stroke-width="1.4"/>
      <text x="13" y="16.5" fill="#ffffff" font-family="system-ui, sans-serif" font-weight="900" font-size="9.5" text-anchor="middle">H</text>
      <text x="26" y="16.5" fill="#ffffff" font-family="system-ui, sans-serif" font-weight="800" font-size="10.5">HYD BASE</text>
      <circle cx="88" cy="13" r="2.5" fill="#38bdf8"/>
    </svg>
  `);
}

function createRestrictedZoneBadgeSvg() {
  return "data:image/svg+xml;utf8," + encodeURIComponent(`
    <svg xmlns="http://www.w3.org/2000/svg" width="332" height="84" viewBox="0 0 166 42">
      <rect x="2" y="2" width="162" height="38" rx="10" fill="#7f1d1d" fill-opacity="0.95" stroke="#ef4444" stroke-width="2"/>
      <path d="M26 10 L37 29 L15 29 Z" fill="#ffffff"/>
      <path d="M26 13 L34 27 L18 27 Z" fill="#7f1d1d"/>
      <line x1="26" y1="17" x2="26" y2="22" stroke="#ffffff" stroke-width="2.2" stroke-linecap="round"/>
      <circle cx="26" cy="25" r="1.1" fill="#ffffff"/>
      <text x="94" y="26" fill="#ffffff" font-family="system-ui, -apple-system, sans-serif" font-weight="800" font-size="13.5" text-anchor="middle">Restricted Zone</text>
    </svg>
  `);
}

export function getDroneStyle(drone) {
  const st = String(drone.status || "").toLowerCase();
  const conn = String(drone.connectionStatus || "").toUpperCase();
  const flight = String(drone.flightState || "").toUpperCase();
  const mission = String(drone.missionStatus || drone.mission || "").toUpperCase();
  const bat = drone.battery !== null && drone.battery !== undefined ? Math.round(Number(drone.battery)) : 80;

  // Offline or failed
  if (st === "offline" || conn === "OFFLINE" || flight === "OFFLINE" || flight === "FAILED" || mission === "FAILED") {
    return {
      color: "#ef4444",
      statusText: "Offline",
      type: "offline",
      polylineColor: Color.fromCssColorString("#ef4444"),
    };
  }

  // Returning to Base
  if (st === "returning to base" || flight === "RETURNING_TO_BASE" || mission === "RETURNING_TO_BASE") {
    return {
      color: "#f59e0b",
      statusText: `Returning | ${bat}%`,
      type: "returning",
      polylineColor: Color.fromCssColorString("#f59e0b"),
    };
  }

  // Low battery
  if (drone.lowBattery || st === "low battery" || flight === "LOW_BATTERY" || bat <= 20) {
    return {
      color: "#fbbf24",
      statusText: `Low Battery | ${bat}%`,
      type: "low-battery",
      polylineColor: Color.fromCssColorString("#fbbf24"),
    };
  }

  // In Flight / En Route
  if (st === "in flight" || flight === "IN_FLIGHT" || mission === "IN_PROGRESS" || st === "en route") {
    return {
      color: "#00a8ff",
      statusText: `En Route | ${bat}%`,
      type: "in-flight",
      polylineColor: Color.fromCssColorString("#00a8ff"),
    };
  }

  // Default: Online / Idle
  return {
    color: "#00e676",
    statusText: `Online | ${bat}%`,
    type: "online",
    polylineColor: Color.fromCssColorString("#00e676"),
  };
}

export default function CesiumFleetMap({
  drones = [],
  selectedDrone,
  onSelectDrone,
  onOpenDetails,
  variant = "full",
  restrictedZones = RESTRICTED_ZONES,
}) {
  const mapRef = useRef(null);
  const viewerRef = useRef(null);
  const dronesRef = useRef(drones);
  const selectRef = useRef(onSelectDrone);
  const selectedDroneRef = useRef(selectedDrone);
  const routePositionsMap = useRef(new Map());

  const [layer, setLayer] = useState("satellite");
  const [searchQuery, setSearchQuery] = useState("");
  const [panelMinimized, setPanelMinimized] = useState(false);
  const [dismissedDroneId, setDismissedDroneId] = useState(null);
  const selectedDroneId = selectedDrone?.id;
  const panelClosed = Boolean(selectedDroneId && dismissedDroneId === selectedDroneId);

  useEffect(() => {
    dronesRef.current = drones;
    selectRef.current = onSelectDrone;
  }, [drones, onSelectDrone]);

  useEffect(() => {
    selectedDroneRef.current = selectedDrone;
  }, [selectedDrone]);

  // Initialize Cesium Viewer
  useEffect(() => {
    if (!mapRef.current || viewerRef.current) return;

    const viewer = new Viewer(mapRef.current, {
      baseLayer: false,
      baseLayerPicker: false,
      geocoder: false,
      homeButton: false,
      sceneModePicker: false,
      navigationHelpButton: false,
      animation: false,
      timeline: false,
      fullscreenButton: false,
      infoBox: false,
      selectionIndicator: false,
      shouldAnimate: false,
      terrainProvider: new EllipsoidTerrainProvider(),
      requestRenderMode: true,
      maximumRenderTimeChange: Number.POSITIVE_INFINITY,
      resolutionScale: Math.min(window.devicePixelRatio || 1, 1.5),
      targetFrameRate: 30,
    });

    viewerRef.current = viewer;

    // Default: Esri World Imagery (satellite)
    const satelliteProvider = new UrlTemplateImageryProvider({
      url:
        "https://server.arcgisonline.com/ArcGIS/rest/services/" +
        "World_Imagery/MapServer/tile/{z}/{y}/{x}",
      maximumLevel: 19,
      credit: "Tiles © Esri",
    });

    viewer.imageryLayers.removeAll();
    viewer.imageryLayers.addImageryProvider(satelliteProvider);

    // Fallback local satellite tile if offline
    SingleTileImageryProvider.fromUrl("/assets/map-satellite.jpg", {
      rectangle: Rectangle.fromDegrees(73, 12, 83, 22),
    })
      .then((provider) => {
        if (!viewer.isDestroyed() && viewer.imageryLayers.length === 0) {
          viewer.imageryLayers.addImageryProvider(provider);
        }
      })
      .catch(() => {});

    viewer.scene.globe.show = true;
    viewer.scene.globe.depthTestAgainstTerrain = false;
    viewer.scene.globe.baseColor = Color.fromCssColorString("#10243d");

    viewer.scene.screenSpaceCameraController.enableRotate = true;
    viewer.scene.screenSpaceCameraController.enableZoom = true;

    // Initial camera view
    viewer.camera.setView({
      destination: Cartesian3.fromDegrees(
        78.4900,
        17.3960,
        variant === "compact" ? 36000 : 25000
      ),
    });

    // Restricted Zones / Geofences (clean polygon & perimeter border without redundant overlapping text labels)
    restrictedZones.forEach((zone, idx) => {
      const coords = zone.coordinates || [];
      if (coords.length >= 3) {
        const flatPositions = coords.flatMap((pt) => [Number(pt.lon), Number(pt.lat)]);

        // Red semi-transparent polygon
        viewer.entities.add({
          id: `aerosaga-geofence-${zone.id || idx}`,
          name: zone.name,
          polygon: {
            hierarchy: new PolygonHierarchy(Cartesian3.fromDegreesArray(flatPositions)),
            material: Color.fromCssColorString("rgba(220, 38, 38, 0.28)"),
            height: 0,
          },
        });

        // Red perimeter line
        viewer.entities.add({
          id: `aerosaga-geofence-border-${zone.id || idx}`,
          polyline: {
            positions: Cartesian3.fromDegreesArray([...flatPositions, flatPositions[0], flatPositions[1]]),
            width: 2.5,
            material: Color.fromCssColorString("#ef4444"),
            clampToGround: false,
          },
        });
      }
    });

    // Home Base Depot entity & landing pad
    viewer.entities.add({
      id: "aerosaga-home-base-pad",
      position: Cartesian3.fromDegrees(BASE.longitude, BASE.latitude, 0),
      ellipse: {
        semiMajorAxis: 55,
        semiMinorAxis: 55,
        material: Color.fromCssColorString("rgba(37, 99, 235, 0.28)"),
        outline: true,
        outlineColor: Color.fromCssColorString("#38bdf8"),
        outlineWidth: 3,
      },
    });

    viewer.entities.add({
      id: "aerosaga-home-base",
      name: "Hyderabad Base (Depot)",
      position: Cartesian3.fromDegrees(BASE_LOCATION.longitude, BASE_LOCATION.latitude, 2),
      billboard: {
        image: getHomeBaseMarkerImage(),
        width: 98,
        height: 26,
        verticalOrigin: VerticalOrigin.CENTER,
        pixelOffset: new Cartesian2(0, 0),
        disableDepthTestDistance: Number.POSITIVE_INFINITY,
        eyeOffset: new Cartesian3(0, 0, -20),
      },
      properties: { type: "home-base" },
    });

    // Screen click handler for selecting drones or base
    const handler = new ScreenSpaceEventHandler(viewer.scene.canvas);

    handler.setInputAction((movement) => {
      const picked = viewer.scene.pick(movement.position);
      const entity = picked?.id;
      const droneId = entity?.properties?.droneId?.getValue?.();

      if (droneId) {
        const drone = dronesRef.current.find((item) => item.id === droneId);
        if (drone) {
          selectRef.current?.(drone);
        }
        return;
      }

      const entityType = entity?.properties?.type?.getValue?.();
      if (entityType === "home-base") {
        viewer.camera.flyTo({
          destination: Cartesian3.fromDegrees(BASE.longitude, BASE.latitude, 14000),
          duration: 1.2,
        });
      }
    }, ScreenSpaceEventType.LEFT_CLICK);

    return () => {
      handler.destroy();
      if (!viewer.isDestroyed()) {
        viewer.destroy();
      }
      viewerRef.current = null;
    };
  }, [variant, restrictedZones]);

  // Update drone markers, labels, flight paths, and waypoints
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;

    const managedIds = new Set();
    viewer.entities.suspendEvents();

    try {
      drones.forEach((drone) => {
        if (drone.lat === null || drone.lon === null || drone.lat === undefined || drone.lon === undefined) return;
        const latitude = Number(drone.lat);
        const longitude = Number(drone.lon);
        if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) return;

        const droneId = String(drone.id);
        const shortId = formatShortId(droneId);
        const markerId = `aerosaga-drone-${droneId}`;
        const isSelected = selectedDroneId === drone.id;
        const isActiveFlight =
          drone.status === "In Flight" ||
          drone.status === "En Route" ||
          drone.status === "Returning to Base" ||
          drone.flightState === "IN_FLIGHT" ||
          drone.flightState === "RETURNING_TO_BASE" ||
          drone.missionStatus === "IN_PROGRESS" ||
          drone.missionStatus === "RETURNING_TO_BASE";

        // Only show drones on the Cesium map when they are actively flying (airborne or returning).
        // Stationary, docked, idle, and offline drones are hidden from the map to keep it clean.
        if (!isActiveFlight) {
          return;
        }

        const style = getDroneStyle(drone);
        const position = Cartesian3.fromDegrees(longitude, latitude, Math.max(20, Number(drone.altitude) || 20));

        // Active flying drones show compact circular badges (48x48)
        // Selected drone shows wide pill (186x56) with short ID and live status
        const showPill = isSelected;
        const markerImage = getDroneMarkerImage({
          shortId,
          statusText: style.statusText,
          color: style.color,
          showPill,
        });
        const billboardWidth = showPill ? 186 : 48;
        const billboardHeight = showPill ? 56 : 48;
        const pixelOffset = showPill ? new Cartesian2(65, 14) : new Cartesian2(0, 0);

        let marker = viewer.entities.getById(markerId);
        if (!marker) {
          viewer.entities.add({
            id: markerId,
            name: droneId,
            position,
            billboard: {
              image: markerImage,
              width: billboardWidth,
              height: billboardHeight,
              verticalOrigin: VerticalOrigin.CENTER,
              pixelOffset,
              disableDepthTestDistance: Number.POSITIVE_INFINITY,
              eyeOffset: isSelected ? new Cartesian3(0, 0, -50) : new Cartesian3(0, 0, 0),
            },
            properties: { droneId },
          });
        } else {
          marker.position = position;
          marker.billboard.image = markerImage;
          marker.billboard.width = billboardWidth;
          marker.billboard.height = billboardHeight;
          marker.billboard.pixelOffset = pixelOffset;
          marker.billboard.eyeOffset = isSelected ? new Cartesian3(0, 0, -50) : new Cartesian3(0, 0, 0);
        }
        managedIds.add(markerId);

        // Flight Paths & Waypoints: Draw for drones with active flights or waypoints
        const routeId = `aerosaga-route-${droneId}`;
        let waypointsList = [];

        if (Array.isArray(drone.waypoints) && drone.waypoints.length > 0) {
          waypointsList = drone.waypoints.map((pt) => ({
            lon: Number(pt.lon ?? pt.longitude),
            lat: Number(pt.lat ?? pt.latitude),
            name: String(pt.name || ""),
          }));
        } else if (isActiveFlight || (isSelected && drone.currentMission)) {
          // Derive destination coordinates when waypoints array is not populated
          const derived = getDerivedDestinationCoords(drone);
          waypointsList = [{
            lon: derived.lon,
            lat: derived.lat,
            name: derived.name,
          }];
        }

        const isReturning =
          drone.status === "Returning to Base" ||
          drone.flightState === "RETURNING_TO_BASE" ||
          drone.missionStatus === "RETURNING_TO_BASE" ||
          (waypointsList.length > 0 && waypointsList[0].name.toUpperCase().includes("HOME"));

        // Draw flight path if waypoints exist (or returning) and drone is active or selected
        if ((waypointsList.length > 0 || isReturning) && (isActiveFlight || isSelected)) {
          const droneAlt = Math.max(20, Number(drone.altitude) || 20);
          const dronePosWithAlt = Cartesian3.fromDegrees(longitude, latitude, droneAlt);
          const basePosWithAlt = Cartesian3.fromDegrees(BASE.longitude, BASE.latitude, 20);

          const routePositions = isReturning
            ? [
                dronePosWithAlt,
                basePosWithAlt,
              ]
            : [
                basePosWithAlt,
                dronePosWithAlt,
                ...waypointsList.map((pt) => Cartesian3.fromDegrees(pt.lon, pt.lat, 20)),
              ];

          // Outbound and return paths must use consistent, clearly distinguishable colors:
          // Outbound: Vivid Electric Cyan (#00e5ff / selected: #38bdf8)
          // Return: Vivid Amber / Gold (#f59e0b / selected: #fbbf24)
          const polylineColor = isReturning
            ? (isSelected ? Color.fromCssColorString("#fbbf24") : Color.fromCssColorString("#f59e0b"))
            : (isSelected ? Color.fromCssColorString("#38bdf8") : Color.fromCssColorString("#00e5ff"));

          routePositionsMap.current.set(routeId, routePositions);

          let route = viewer.entities.getById(routeId);
          if (!route) {
            viewer.entities.add({
              id: routeId,
              polyline: {
                positions: new CallbackProperty(() => routePositionsMap.current.get(routeId) || [], false),
                width: isSelected ? 4.0 : 3.0,
                material: new PolylineDashMaterialProperty({
                  color: polylineColor,
                  dashLength: isReturning ? 12 : 16,
                }),
                clampToGround: false,
              },
            });
          } else {
            // Update material color if changed
            if (route.polyline.material?.color?.getValue?.() !== polylineColor) {
              route.polyline.material.color = polylineColor;
            }
            route.polyline.width = isSelected ? 4.0 : 3.0;
          }
          managedIds.add(routeId);

          // Waypoint markers along the route (e.g. delivery drop destination)
          waypointsList.forEach((pt, wpIdx) => {
            const wpId = `aerosaga-wp-${droneId}-${wpIdx}`;
            const wpPos = Cartesian3.fromDegrees(pt.lon, pt.lat, 20);
            const wpImage = getWaypointMarkerImage(style.color);
            let waypoint = viewer.entities.getById(wpId);
            if (!waypoint) {
              viewer.entities.add({
                id: wpId,
                position: wpPos,
                billboard: {
                  image: wpImage,
                  width: 24,
                  height: 24,
                  verticalOrigin: VerticalOrigin.CENTER,
                  disableDepthTestDistance: Number.POSITIVE_INFINITY,
                },
              });
            } else {
              waypoint.position = wpPos;
              waypoint.billboard.image = wpImage;
            }
            managedIds.add(wpId);
          });
        }
      });

      // Clean up removed entities
      [...viewer.entities.values].forEach((entity) => {
        const isManaged =
          entity.id?.startsWith("aerosaga-drone-") ||
          entity.id?.startsWith("aerosaga-route-") ||
          entity.id?.startsWith("aerosaga-wp-");
        if (isManaged && !managedIds.has(entity.id)) {
          viewer.entities.remove(entity);
        }
      });
    } finally {
      viewer.entities.resumeEvents();
    }
    viewer.scene.requestRender();
  }, [drones, selectedDroneId, variant]);

  // Focus camera when a drone is selected
  useEffect(() => {
    const viewer = viewerRef.current;
    const drone = selectedDroneRef.current;
    if (variant !== "full" || !viewer || viewer.isDestroyed() || !drone) return;
    if (drone.lat === null || drone.lon === null || drone.lat === undefined || drone.lon === undefined) return;

    const lat = Number(drone.lat);
    const lon = Number(drone.lon);
    if (!Number.isFinite(lat) || !Number.isFinite(lon)) return;

    viewer.camera.flyTo({
      destination: Cartesian3.fromDegrees(lon, lat, 6000),
      duration: 1.1,
    });
  }, [selectedDroneId, variant]);

  // Map Controls
  const zoomIn = useCallback(() => {
    const viewer = viewerRef.current;
    if (viewer && !viewer.isDestroyed()) {
      viewer.camera.zoomIn(3000);
      viewer.scene.requestRender();
    }
  }, []);

  const zoomOut = useCallback(() => {
    const viewer = viewerRef.current;
    if (viewer && !viewer.isDestroyed()) {
      viewer.camera.zoomOut(3000);
      viewer.scene.requestRender();
    }
  }, []);

  const resetToBase = useCallback(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;
    viewer.camera.flyTo({
      destination: Cartesian3.fromDegrees(78.4900, 17.3960, variant === "compact" ? 36000 : 25000),
      duration: 1.2,
    });
  }, [variant]);

  const changeLayer = useCallback((nextLayer) => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;

    viewer.imageryLayers.removeAll();
    if (nextLayer === "street") {
      viewer.imageryLayers.addImageryProvider(
        new UrlTemplateImageryProvider({
          url: "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
          credit: "© OpenStreetMap contributors",
          maximumLevel: 19,
        })
      );
    } else {
      viewer.imageryLayers.addImageryProvider(
        new UrlTemplateImageryProvider({
          url:
            "https://server.arcgisonline.com/ArcGIS/rest/services/" +
            "World_Imagery/MapServer/tile/{z}/{y}/{x}",
          maximumLevel: 19,
          credit: "Tiles © Esri",
        })
      );
    }
    viewer.scene.requestRender();
    setLayer(nextLayer);
  }, []);

  const toggleFullscreen = useCallback(() => {
    const element = mapRef.current?.parentElement;
    if (!element) return;
    if (!document.fullscreenElement) {
      element.requestFullscreen?.().catch(() => {});
    } else {
      document.exitFullscreen?.().catch(() => {});
    }
  }, []);

  const handleSearchKeyDown = useCallback((event) => {
    if (event.key !== "Enter") return;
    const query = searchQuery.trim().toLowerCase();
    if (!query) return;

    const matchedDrone = dronesRef.current.find(
      (d) => d.id.toLowerCase().includes(query) || formatShortId(d.id).toLowerCase() === query
    );

    if (matchedDrone && Number.isFinite(Number(matchedDrone.lat)) && Number.isFinite(Number(matchedDrone.lon))) {
      selectRef.current?.(matchedDrone);
      viewerRef.current?.camera.flyTo({
        destination: Cartesian3.fromDegrees(Number(matchedDrone.lon), Number(matchedDrone.lat), 5500),
        duration: 1.2,
      });
    } else if (query.includes("base") || query.includes("hyderabad")) {
      resetToBase();
    } else if (query.includes("zone") || query.includes("restricted")) {
      viewerRef.current?.camera.flyTo({
        destination: Cartesian3.fromDegrees(RESTRICTED_ZONES[0].center.lon, RESTRICTED_ZONES[0].center.lat, 8000),
        duration: 1.2,
      });
    }
  }, [searchQuery, resetToBase]);

  return (
    <div className={`cesium-map-shell variant-${variant}`}>
      <div ref={mapRef} className="cesium-map-canvas" />

      {/* Top Map Controls */}
      <div className="map-top-bar">
        <div className="map-layer-switch" role="group" aria-label="Map layer">
          <button
            type="button"
            className={layer === "street" ? "active" : ""}
            onClick={() => changeLayer("street")}
          >
            Map
          </button>
          <button
            type="button"
            className={layer === "satellite" ? "active" : ""}
            onClick={() => changeLayer("satellite")}
          >
            Satellite
          </button>
        </div>

        <div className="map-search-bar">
          <Icon name="search" size={16} />
          <input
            type="search"
            placeholder="Search location or drone..."
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            onKeyDown={handleSearchKeyDown}
            aria-label="Search map location or drone"
          />
        </div>

        <button
          type="button"
          className="map-fullscreen-btn"
          onClick={toggleFullscreen}
          title="Fullscreen map"
          aria-label="Fullscreen map"
        >
          <Icon name="maximize" size={17} />
        </button>
      </div>

      {/* Right-hand side toolbar */}
      <div className="map-controls-right">
        <button type="button" onClick={resetToBase} title="Center on Hyderabad Base" aria-label="Center on Hyderabad Base">
          <Icon name="target" size={18} />
        </button>
        <button type="button" onClick={zoomIn} title="Zoom in" aria-label="Zoom in">
          <Icon name="plus" size={18} />
        </button>
        <button type="button" onClick={zoomOut} title="Zoom out" aria-label="Zoom out">
          <Icon name="minus" size={18} />
        </button>
        <button
          type="button"
          onClick={() => changeLayer(layer === "satellite" ? "street" : "satellite")}
          title="Toggle Satellite / Map layer"
          aria-label="Toggle Satellite / Map layer"
        >
          <Icon name="layers" size={18} />
        </button>
      </div>

      {/* Bottom-left Scale Bar */}
      <div className="map-scale-bar">
        <span>2 km</span>
        <div className="scale-bracket" />
      </div>

      {/* Bottom-right Legend */}
      <div className="map-legend-bar">
        <div className="legend-item">
          <span className="legend-line flight-path outbound" />
          <span>Outbound</span>
        </div>
        <div className="legend-item">
          <span className="legend-line flight-path return-leg" />
          <span>Return</span>
        </div>
        <div className="legend-item">
          <span className="legend-circle-wp" />
          <span>Waypoint</span>
        </div>
        <div className="legend-item">
          <span className="legend-rect-geofence" />
          <span>Geofence</span>
        </div>
      </div>

      {/* Selected Drone Inspection Panel - Clean, responsive, minimizable/closable */}
      {selectedDrone && !panelClosed && (
        <div className={`map-selected-drone ${panelMinimized ? "minimized" : ""}`}>
          <div className="map-selected-top">
            <div className="map-selected-info">
              <small>SELECTED DRONE</small>
              <strong>{panelMinimized ? formatShortId(selectedDrone.id) : `${selectedDrone.id} (${formatShortId(selectedDrone.id)})`}</strong>
            </div>
            <span className={`selected-status ${String(selectedDrone.status).toLowerCase().replace(/\s+/g, "-")}`}>
              {selectedDrone.status}
            </span>
            <div className="map-panel-actions">
              <button
                type="button"
                className="icon-btn-panel"
                onClick={() => setPanelMinimized((prev) => !prev)}
                title={panelMinimized ? "Expand panel" : "Minimize panel"}
                aria-label={panelMinimized ? "Expand panel" : "Minimize panel"}
              >
                <Icon name={panelMinimized ? "maximize" : "minus"} size={13} />
              </button>
              <button
                type="button"
                className="icon-btn-panel"
                onClick={() => setDismissedDroneId(selectedDroneId)}
                title="Close panel"
                aria-label="Close panel"
              >
                <Icon name="close" size={13} />
              </button>
            </div>
          </div>

          {!panelMinimized && (
            <>
              <div className="map-selected-stats">
                <div>
                  <small>Battery</small>
                  <strong>{formatBattery(selectedDrone.battery)}</strong>
                </div>
                <div>
                  <small>Altitude</small>
                  <strong>{roundNumber(selectedDrone.altitude, 1) ?? 0} m</strong>
                </div>
                <div>
                  <small>Speed</small>
                  <strong>{roundNumber(selectedDrone.speed, 1) ?? 0} m/s</strong>
                </div>
                <div>
                  <small>Heading</small>
                  <strong>{Math.round(Number(selectedDrone.heading) || 0)}°</strong>
                </div>
                <div className="stat-col-wide">
                  <small>Waypoint</small>
                  <strong>{String(selectedDrone.currentWaypoint || "HOME BASE").replaceAll("_", " ")}</strong>
                </div>
              </div>

              {onOpenDetails && (
                <button
                  type="button"
                  className="map-selected-open"
                  onClick={() => onOpenDetails(selectedDrone)}
                >
                  Open Drone Command Page →
                </button>
              )}
            </>
          )}
        </div>
      )}

      {selectedDrone && panelClosed && (
        <button
          type="button"
          className="map-reopen-panel-btn"
          onClick={() => {
            setDismissedDroneId(null);
            setPanelMinimized(false);
          }}
          title="Show selected drone info"
        >
          <Icon name="fleet" size={13} /> {formatShortId(selectedDrone.id)} Selected
        </button>
      )}
    </div>
  );
}
