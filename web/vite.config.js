import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The API is reached through this server, so the app and the API share one address
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5180,
    strictPort: true,
    proxy: { '/api': 'http://127.0.0.1:8090' },
  },
});
