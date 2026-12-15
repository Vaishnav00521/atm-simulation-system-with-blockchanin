import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// https://vite.dev/config/
const api = {
  '/api': 'http://localhost:8081',
  '/ws': { target: 'ws://localhost:8081', ws: true },
}

export default defineConfig({
  plugins: [react()],
  // As in production, the page and the API are one site
  server: { proxy: api },
  preview: { proxy: api },
  define: {
    // Polyfill 'global' for any libraries that expect Node.js globals
    global: 'globalThis',
  },
  build: {
    // The 3D scene (three.js) is one lazy chunk of about 136 KB compressed, fetched only on the
    // sign-in page and only when 3D is allowed; scripts/check-size.js holds every budget
    chunkSizeWarningLimit: 600,
    rollupOptions: {
      output: {
        // Libraries that change less often than the application, so browsers keep them
        manualChunks(id) {
          if (/node_modules[\\/](react|react-dom|react-router|react-router-dom|scheduler)[\\/]/.test(id)) return 'react'
          if (/node_modules[\\/](framer-motion|motion-dom|motion-utils)[\\/]/.test(id)) return 'motion'
          return undefined
        },
      },
    },
  },
})
