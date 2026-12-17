import { defineConfig } from "vitest/config";
import react from "@vitejs/plugin-react";

// En développement (npm run dev), /api est relayé vers le frontend Docker Compose (port 3000),
// qui le route lui-même vers les microservices.
export default defineConfig({
  plugins: [react()],
  server: { port: 5173, proxy: { "/api": "http://localhost:3000" } },
  test: { environment: "jsdom", globals: true, setupFiles: ["./src/test/setup.ts"] },
});
