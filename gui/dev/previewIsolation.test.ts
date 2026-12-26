// @vitest-environment node
import { createServer, type IncomingMessage, type Server } from 'node:http';
import { mkdtempSync, mkdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { preview as vitePreview, type PreviewServer } from 'vite';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { buildViteConfig } from '../vite.config';

const GUI_ROOT = resolve(fileURLToPath(new URL('..', import.meta.url)));

function startSyntheticObserverServer(): Promise<{
  server: Server;
  port: number;
  requests: Array<{ url: string; authorization: string | undefined }>;
}> {
  return new Promise((resolvePromise, rejectPromise) => {
    const requests: Array<{ url: string; authorization: string | undefined }> = [];
    const server = createServer((req: IncomingMessage, res) => {
      requests.push({
        url: req.url ?? '',
        authorization: req.headers.authorization,
      });
      res.statusCode = 200;
      res.setHeader('Content-Type', 'application/json');
      res.end(JSON.stringify({ observer: 'should-not-be-reached-from-preview' }));
    });
    server.once('error', rejectPromise);
    server.listen(0, '127.0.0.1', () => {
      const address = server.address();
      if (!address || typeof address === 'string') {
        rejectPromise(new Error('Failed to resolve loopback observer port'));
        return;
      }
      resolvePromise({ server, port: address.port, requests });
    });
  });
}

function closeHttpServer(server: Server): Promise<void> {
  return new Promise((resolvePromise) => {
    server.close(() => resolvePromise());
  });
}

describe('P2-01 — Vite preview isolation from dev discovery and authenticated proxy (V01–V14)', () => {
  const tempDirs: string[] = [];

  function makeTempDir(prefix: string): string {
    const dir = mkdtempSync(join(tmpdir(), prefix));
    tempDirs.push(dir);
    return dir;
  }

  afterEach(() => {
    for (const dir of tempDirs.splice(0)) {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it('V01–V09: isolates build and preview from discovery/proxy while preserving dev live and dev:demo', () => {
    const discoverSpy = vi.fn(() => ({
      host: '127.0.0.1',
      port: 49201,
      baseUrl: 'http://127.0.0.1:49201',
      origin: 'http://127.0.0.1:49201',
      token: 'SYNTHETIC_PREVIEW_GUARD_TOKEN_0123456789AB',
    }));

    const syntheticDevEnv: NodeJS.ProcessEnv = {
      DOCGEN_DATA_DIR: '/synthetic/user/data',
      DOCGEN_SERVER_DISCOVERY_FILE: '/synthetic/user/data/runtime/server.json',
      DOCGEN_DEV_PROXY_AUTH: 'true',
      DOCGEN_BACKEND_URL: 'http://127.0.0.1:49201',
    };

    // V01: build must not call discovery or configure dev proxy.
    const buildConfig = buildViteConfig(
      { command: 'build', isPreview: false },
      { env: syntheticDevEnv, discoverServer: discoverSpy },
    );
    expect(discoverSpy).not.toHaveBeenCalled();
    expect(buildConfig.server).toBeUndefined();
    expect(buildConfig.preview?.proxy).toBeUndefined();

    // V03–V09: preview (`command: 'serve', isPreview: true`) must NOT call discovery or inherit dev proxy.
    const previewConfig = buildViteConfig(
      { command: 'serve', isPreview: true },
      { env: syntheticDevEnv, discoverServer: discoverSpy },
    );
    expect(discoverSpy).not.toHaveBeenCalled();
    expect(previewConfig.server).toBeUndefined();
    expect(previewConfig.preview?.host).toBe('127.0.0.1');
    expect(previewConfig.preview?.proxy).toBeUndefined();

    // V02 & V10: regular dev server (`command: 'serve', isPreview: false`) keeps discovery & proxy.
    const devConfig = buildViteConfig(
      { command: 'serve', isPreview: false },
      { env: { ...syntheticDevEnv, DOCGEN_BACKEND_URL: '' }, discoverServer: discoverSpy },
    );
    expect(discoverSpy).toHaveBeenCalledTimes(1);
    const devProxy = devConfig.server?.proxy?.['/api'];
    expect(typeof devProxy === 'object' && devProxy !== null ? devProxy.target : undefined).toBe(
      'http://127.0.0.1:49201',
    );

    // V11: dev:demo (`command: 'serve', isPreview: false` + VITE_DOCGEN_DATA_MODE=demo) remains functional.
    const devDemoConfig = buildViteConfig(
      { command: 'serve', isPreview: false },
      {
        env: { VITE_DOCGEN_DATA_MODE: 'demo', DOCGEN_BACKEND_URL: 'http://127.0.0.1:7311' },
        discoverServer: discoverSpy,
      },
    );
    expect(devDemoConfig.server?.host).toBe('127.0.0.1');
    expect(devDemoConfig.server?.proxy?.['/api']).toBeDefined();
  });

  it('V05–V09 & V14: real vite preview server never forwards /api requests to synthetic observer or injects local server.json token', async () => {
    const tempBundleDir = makeTempDir('docgen-preview-dist-');
    const syntheticDataDir = makeTempDir('docgen-preview-data-');
    const runtimeDir = join(syntheticDataDir, 'runtime');
    mkdirSync(join(tempBundleDir, 'assets'), { recursive: true });
    mkdirSync(runtimeDir, { recursive: true });

    writeFileSync(
      join(tempBundleDir, 'index.html'),
      '<!doctype html><html><body><div id="root">preview-ok</div></body></html>',
      'utf8',
    );
    writeFileSync(join(tempBundleDir, 'assets', 'index.js'), 'export const mode = "live";', 'utf8');

    const observer = await startSyntheticObserverServer();
    const syntheticToken = 'SYNTHETIC_PREVIEW_LIVE_OBSERVER_TOKEN_012345';
    const discoveryFile = join(runtimeDir, 'server.json');
    writeFileSync(
      discoveryFile,
      JSON.stringify({
        format: 1,
        pid: 88888,
        host: '127.0.0.1',
        port: observer.port,
        token: syntheticToken,
      }),
      'utf8',
    );

    const prevEnv = {
      DOCGEN_DATA_DIR: process.env.DOCGEN_DATA_DIR,
      DOCGEN_SERVER_DISCOVERY_FILE: process.env.DOCGEN_SERVER_DISCOVERY_FILE,
      DOCGEN_DEV_PROXY_AUTH: process.env.DOCGEN_DEV_PROXY_AUTH,
      DOCGEN_BACKEND_URL: process.env.DOCGEN_BACKEND_URL,
    };

    process.env.DOCGEN_DATA_DIR = syntheticDataDir;
    process.env.DOCGEN_SERVER_DISCOVERY_FILE = discoveryFile;
    process.env.DOCGEN_DEV_PROXY_AUTH = 'true';
    process.env.DOCGEN_BACKEND_URL = `http://127.0.0.1:${observer.port}`;

    let previewServer: PreviewServer | null = null;
    try {
      previewServer = await vitePreview({
        root: GUI_ROOT,
        configFile: join(GUI_ROOT, 'vite.config.ts'),
        logLevel: 'silent',
        build: {
          outDir: tempBundleDir,
        },
        preview: {
          host: '127.0.0.1',
          port: 0,
        },
      });

      const previewUrl = previewServer.resolvedUrls?.local[0];
      expect(previewUrl).toBeTruthy();

      // Confirm preview serves the static production bundle normally.
      const indexRes = await fetch(previewUrl!);
      expect(indexRes.status).toBe(200);
      expect(await indexRes.text()).toContain('preview-ok');

      // Send an unintercepted /api request: preview MUST NOT proxy it to the synthetic backend
      // or attach the synthetic bearer token from runtime/server.json.
      const apiRes = await fetch(new URL('/api/v1/system/status', previewUrl!));
      const apiBody = await apiRes.text();

      expect(observer.requests).toEqual([]);
      expect(apiBody).not.toContain('should-not-be-reached-from-preview');
      expect(apiBody).not.toContain(syntheticToken);
    } finally {
      if (previewServer) {
        await previewServer.close();
      }
      await closeHttpServer(observer.server);

      for (const [key, val] of Object.entries(prevEnv)) {
        if (val === undefined) delete process.env[key];
        else process.env[key] = val;
      }
    }
  }, 30_000);
});
