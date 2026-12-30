import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// Served at https://pay.globalunderscore.com/ — /checkout/{token} is handled by index.html (SPA fallback),
// /checkout-api/** goes to the GU Pay server (same origin, no CORS).
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5174,
    proxy: { '/checkout-api': 'http://localhost:8090' },
  },
  build: {
    sourcemap: false,
    // no inline scripts or styles: compatible with a strict Content-Security-Policy
    assetsInlineLimit: 0,
  },
  test: { environment: 'node' },
})
