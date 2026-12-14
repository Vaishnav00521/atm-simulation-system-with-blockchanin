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
