import type { DataMode } from '@/types/domain';

export interface ApiRuntimeConfig {
  baseUrl: string;
  dataMode: DataMode;
  requestTimeoutMs: number;
}

const DEFAULT_BASE_URL = 'http://127.0.0.1:8080';
const DEFAULT_TIMEOUT_MS = 15_000;

export function resolveRuntimeConfig(env: Record<string, string | boolean | undefined> = import.meta.env): ApiRuntimeConfig {
  const rawBaseUrl = typeof env.VITE_DOCGEN_API_BASE_URL === 'string'
    ? env.VITE_DOCGEN_API_BASE_URL.trim()
    : '';

  const baseUrl = (rawBaseUrl || DEFAULT_BASE_URL).replace(/\/+$/, '');

  const isProd = env.PROD === true || env.PROD === 'true';
  const rawMode = typeof env.VITE_DOCGEN_DATA_MODE === 'string'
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
