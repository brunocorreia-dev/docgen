import type { DataMode } from '@/types/domain';

export interface ApiRuntimeConfig {
  baseUrl: string;
  dataMode: DataMode;
  requestTimeoutMs: number;
}

/**
 * Empty base URL targets same-origin `/api/v1/...`, matching docs/api/frontend-integration.md §2:
 * - In production, the local Java server serves both the GUI static bundle and `/api/v1`.
 * - In development, Vite proxies `/api` to `DOCGEN_BACKEND_URL` (default `http://127.0.0.1:7311`).
 * Set `VITE_DOCGEN_API_BASE_URL` explicitly only when pointing to a custom local origin.
 */
const DEFAULT_BASE_URL = '';
const DEFAULT_TIMEOUT_MS = 15_000;

export function resolveRuntimeConfig(
  env: Record<string, string | boolean | undefined> = import.meta.env,
): ApiRuntimeConfig {
  const rawBaseUrl =
    typeof env.VITE_DOCGEN_API_BASE_URL === 'string'
      ? env.VITE_DOCGEN_API_BASE_URL.trim()
      : '';

  const baseUrl = (rawBaseUrl || DEFAULT_BASE_URL).replace(/\/+$/, '');

  const isProd = import.meta.env.PROD || env.PROD === true || env.PROD === 'true';
  const rawMode =
    !import.meta.env.PROD && typeof env.VITE_DOCGEN_DATA_MODE === 'string'
      ? env.VITE_DOCGEN_DATA_MODE.trim().toLowerCase()
      : '';

  // Never silently enable demo mode in production builds.
  const dataMode: DataMode = !isProd && rawMode === 'demo' ? 'demo' : 'live';

  return {
    baseUrl,
    dataMode,
    requestTimeoutMs: DEFAULT_TIMEOUT_MS,
  };
}
