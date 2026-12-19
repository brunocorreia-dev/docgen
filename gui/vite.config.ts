import { fileURLToPath, URL } from 'node:url';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

// Default local DocGen server port from docs/api/openapi.yaml (0.1.1-draft).
const backendTarget = process.env.DOCGEN_BACKEND_URL?.trim() || 'http://127.0.0.1:7311';
const backendOrigin = new URL(backendTarget).origin;

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    // Proxy /api to the local Java server while rewriting Host and Origin to prevent 403 FORBIDDEN_ORIGIN
    // (docs/api/frontend-integration.md §2 — API intentionally has no CORS).
    proxy: {
      '/api': {
        target: backendTarget,
        changeOrigin: true,
        configure: (proxy) => {
          proxy.on('proxyReq', (proxyReq) => {
            if (proxyReq.getHeader('origin')) {
              proxyReq.setHeader('origin', backendOrigin);
            }
          });
        },
      },
    },
  },
  preview: {
    host: '127.0.0.1',
    port: 4173,
  },
  build: {
    rollupOptions: {
      output: {
        manualChunks: {
          'vendor-react': ['react', 'react-dom', 'react-router-dom'],
          'vendor-query': ['@tanstack/react-query'],
          'vendor-ui': ['@radix-ui/react-dialog', 'lucide-react'],
          'vendor-validation': ['zod'],
        },
      },
    },
  },
});
