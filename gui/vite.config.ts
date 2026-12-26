import { fileURLToPath, URL } from 'node:url';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig, type ConfigEnv, type UserConfig } from 'vite';
import { createProductionIsolationPlugin } from './dev/productionIsolationPlugin';
import { readServerDiscovery, type DiscoveredDocGenServer } from './dev/serverDiscovery';

const GUI_ROOT = fileURLToPath(new URL('.', import.meta.url));

export interface ViteConfigDeps {
  env?: NodeJS.ProcessEnv;
  discoverServer?: () => DiscoveredDocGenServer | null;
}

/**
 * Builds the Vite configuration strictly scoped to the active execution mode
 * (`dev serve`, `build`, or `preview`).
 *
 * SECURITY INVARIANT (P1-02 / P2-01 / AC-12):
 * Local server discovery (`runtime/server.json`), `DOCGEN_*` dev proxy environment variables,
 * and provisional bearer token forwarding are initialized EXCLUSIVELY for the interactive dev
 * server (`command === 'serve' && !isPreview`). Both production builds (`command === 'build'`)
 * and production preview (`command === 'serve' && isPreview === true`) never read
 * `runtime/server.json`, never access local tokens, and never inherit `server.proxy`.
 */
export function buildViteConfig(
  { command, isPreview }: Pick<ConfigEnv, 'command' | 'isPreview'>,
  deps: ViteConfigDeps = {},
): UserConfig {
  const env = deps.env ?? process.env;
  const discoverServer = deps.discoverServer ?? readServerDiscovery;
  const isDevServer = command === 'serve' && !isPreview;

  const baseConfig: UserConfig = {
    plugins: [
      react(),
      tailwindcss(),
      ...(command === 'build' ? [createProductionIsolationPlugin(GUI_ROOT)] : []),
    ],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    preview: {
      host: '127.0.0.1',
      port: 4173,
    },
    build: {
      sourcemap: false,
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
  };

  if (!isDevServer) {
    return baseConfig;
  }

  // Default local DocGen server target from docs/api/openapi.yaml (0.2.0-draft).
  // When DOCGEN_BACKEND_URL is unset, honor an active runtime/server.json port ONLY during `vite` dev serve.
  const initialDiscovery = discoverServer();
  const backendTarget =
    env.DOCGEN_BACKEND_URL?.trim() || initialDiscovery?.baseUrl || 'http://127.0.0.1:7311';
  const backendOrigin = new URL(backendTarget).origin;
  const enableDevProxyToken = env.DOCGEN_DEV_PROXY_AUTH !== 'false';

  return {
    ...baseConfig,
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

              const discovery = discoverServer();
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
  };
}

export default defineConfig((configEnv) => buildViteConfig(configEnv));
