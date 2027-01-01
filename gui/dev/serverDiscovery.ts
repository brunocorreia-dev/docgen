import { lstatSync, readFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { posix, win32 } from 'node:path';

/**
 * Node-only reader for `<data-dir>/runtime/server.json` written by `docgen serve`
 * (ADR 0013 / docs/api/frontend-integration.md §2 & §2.1).
 *
 * SECURITY INVARIANT:
 * This module must ONLY be imported by the local Vite dev server (`vite.config.ts`),
 * never by browser code under `gui/src/`. The bearer token remains strictly inside
 * the local Node dev proxy process and is never logged or bundled into `dist/`.
 */

const EXPECTED_FORMAT = 1;
const MAX_DISCOVERY_BYTES = 4096;
const TOKEN_PATTERN = /^[A-Za-z0-9_-]{32,128}$/;
const IPV4_LOOPBACK_PATTERN =
  /^127\.(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){2}$/;

function joinForPlatform(platform: NodeJS.Platform, ...segments: string[]): string {
  return platform === 'win32' ? win32.join(...segments) : posix.join(...segments);
}

export interface DiscoveredDocGenServer {
  host: string;
  port: number;
  baseUrl: string;
  origin: string;
  token: string;
  contract?: string;
}

export function resolveDefaultDataDir(
  env: NodeJS.ProcessEnv = process.env,
  platform: NodeJS.Platform = process.platform,
  home: string = homedir(),
): string {
  const explicit = env.DOCGEN_DATA_DIR?.trim();
  if (explicit) return explicit;

  if (platform === 'darwin') {
    return joinForPlatform(platform, home, 'Library', 'Application Support', 'DocGen');
  }
  if (platform === 'win32') {
    const localAppData =
      env.LOCALAPPDATA?.trim() || joinForPlatform(platform, home, 'AppData', 'Local');
    return joinForPlatform(platform, localAppData, 'DocGen');
  }
  const xdgDataHome = env.XDG_DATA_HOME?.trim() || joinForPlatform(platform, home, '.local', 'share');
  return joinForPlatform(platform, xdgDataHome, 'docgen');
}

export function resolveDiscoveryFilePath(
  env: NodeJS.ProcessEnv = process.env,
  platform: NodeJS.Platform = process.platform,
  home: string = homedir(),
): string {
  const explicitFile = env.DOCGEN_SERVER_DISCOVERY_FILE?.trim();
  if (explicitFile) return explicitFile;
  return joinForPlatform(platform, resolveDefaultDataDir(env, platform, home), 'runtime', 'server.json');
}

function isLoopbackHost(host: string): boolean {
  return host === '::1' || IPV4_LOOPBACK_PATTERN.test(host);
}

/**
 * Safely reads and validates `<data-dir>/runtime/server.json`.
 * Mirrors Backend `ServerDiscovery.read` defenses: refuses symlinks, oversized files,
 * non-loopback hosts, and malformed tokens that could cause HTTP header injection.
 */
export function readServerDiscovery(
  filePath: string = resolveDiscoveryFilePath(),
): DiscoveredDocGenServer | null {
  try {
    const stat = lstatSync(filePath);
    if (stat.isSymbolicLink() || !stat.isFile() || stat.size === 0 || stat.size > MAX_DISCOVERY_BYTES) {
      return null;
    }

    const raw = readFileSync(filePath, 'utf8');
    const parsed = JSON.parse(raw) as Record<string, unknown>;

    if (parsed.format !== EXPECTED_FORMAT) return null;
    if (typeof parsed.host !== 'string' || !isLoopbackHost(parsed.host)) return null;
    if (
      typeof parsed.port !== 'number' ||
      !Number.isInteger(parsed.port) ||
      parsed.port < 1 ||
      parsed.port > 65535
    ) {
      return null;
    }
    if (typeof parsed.token !== 'string' || !TOKEN_PATTERN.test(parsed.token)) return null;

    const hostLiteral = parsed.host.includes(':') ? `[${parsed.host}]` : parsed.host;
    const baseUrl = `http://${hostLiteral}:${parsed.port}`;

    return {
      host: parsed.host,
      port: parsed.port,
      baseUrl,
      origin: baseUrl,
      token: parsed.token,
      contract: typeof parsed.contract === 'string' ? parsed.contract : undefined,
    };
  } catch {
    return null;
  }
}
