
import { defineConfig, loadEnv } from "vite";
import react from "@vitejs/plugin-react";
import { viteStaticCopy } from "vite-plugin-static-copy";
import { cwd } from "node:process";

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, cwd(), "");
  const backendUrl = env.AEROSAGA_BACKEND_URL || "http://127.0.0.1:8080";

  return {
    plugins: [
      react(),
      viteStaticCopy({
        targets: [
          {
            src: "node_modules/cesium/Build/Cesium/Workers/**",
            dest: "cesium/Workers",
          },
          {
            src: "node_modules/cesium/Build/Cesium/Assets/**",
            dest: "cesium/Assets",
          },
          {
            src: "node_modules/cesium/Build/Cesium/Widgets/**",
            dest: "cesium/Widgets",
          },
          {
            src: "node_modules/cesium/Build/Cesium/ThirdParty/**",
            dest: "cesium/ThirdParty",
          },
        ],
      }),
    ],
    server: {
      proxy: {
        "/api": {
          target: backendUrl,
          changeOrigin: true,
        },
        "/ws": {
          target: backendUrl,
          changeOrigin: true,
          ws: true,
        },
        "/oauth2": {
          target: backendUrl,
          changeOrigin: true,
        },
        "/login": {
          target: backendUrl,
          changeOrigin: true,
        },
        "/logout": {
          target: backendUrl,
          changeOrigin: true,
        },
      },
    },
    define: {
      global: "globalThis",
      CESIUM_BASE_URL: JSON.stringify("/cesium/"),
    },
  };
});
