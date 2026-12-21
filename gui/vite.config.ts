import { fileURLToPath, URL } from 'node:url';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';
import { readServerDiscovery } from './dev/serverDiscovery';

// Default local DocGen server target from docs/api/openapi.yaml (0.2.0-draft).
// When DOCGEN_BACKEND_URL is unset, also honor an active runtime/server.json port at dev startup.
const initialDiscovery = readServerDiscovery();
const backendTarget =
  process.env.DOCGEN_BACKEND_URL?.trim() || initialDiscovery?.baseUrl || 'http://127.0.0.1:7311';
const backendOrigin = new URL(backendTarget).origin;
const enableDevProxyToken = process.env.DOCGEN_DEV_PROXY_AUTH !== 'false';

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
    // Refuse unknown Host headers to protect against DNS rebinding while the provisional dev proxy
    // attaches the local server token (docs/api/frontend-integration.md §2.1).
    allowedHosts: ['127.0.0.1', 'localhost'],
    // Proxy /api to the local Java server while:
    // - rewriting Host and Origin to prevent 403 FORBIDDEN_ORIGIN (§2),
    // - passing Sec-Fetch-Site through untouched so cross-site browser requests remain rejected (§2),
    // - provisionally reading the rotating token from runtime/server.json per request until B9 (`docgen ui`),
    //   strictly inside this Node dev process (never exposed to browser code, logs, or dist/ builds).
    proxy: {
      '/api': {
        target: backendTarget,
        changeOrigin: true,
        configure: (proxy) => {
          proxy.on('proxyReq', (proxyReq, req) => {
            if (proxyReq.getHeader('origin')) {
              proxyReq.setHeader('origin', backendOrigin);
            }

            if (!enableDevProxyToken) return;
            const hasAuth = Boolean(req.headers.authorization);
            const hasSessionCookie =
              typeof req.headers.cookie === 'string' &&
              req.headers.cookie.includes('docgen_session=');
            if (hasAuth || hasSessionCookie) return;

            const discovery = readServerDiscovery();
            if (discovery?.token) {
              proxyReq.setHeader('authorization', `Bearer ${discovery.token}`);
            }
          });
          proxy.on('proxyRes', (proxyRes, _req, res) => {
            const contentType = String(proxyRes.headers['content-type'] ?? '');
            if (contentType.includes('text/event-stream')) {
              // Node defers sending HTTP headers until the first body chunk arrives; flushing on
              // the microtask right after http-proxy writes upstream headers lets EventSource fire
              // `open` immediately rather than waiting 15s for the first `: keep-alive` comment.
              queueMicrotask(() => {
                if (!res.writableEnded) {
                  res.flushHeaders();
                }
              });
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
