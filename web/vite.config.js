import { defineConfig, searchForWorkspaceRoot } from 'vite';
import react from '@vitejs/plugin-react';

// The API is reached through this server, so the app and the API share one address
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5180,
    strictPort: true,
    proxy: { '/api': 'http://127.0.0.1:8090' },
    // The interview page (interviews.html, development only) reads ../docs/PHASE_0_INTERVIEWS.md
    fs: { allow: [searchForWorkspaceRoot(process.cwd()), '../docs/PHASE_0_INTERVIEWS.md'] },
  },
  build: {
    // Only index.html is built: the interview page never ships. The 3D scene is its own chunk,
    // loaded after the page has painted (~140 KB compressed); scripts/check-size.js holds the budget.
    chunkSizeWarningLimit: 600,
  },
});
