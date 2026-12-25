// @vitest-environment node
import { execFileSync } from 'node:child_process';
import { mkdtempSync, mkdirSync, rmSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { build as viteBuild } from 'vite';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { auditProductionBundle } from '../scripts/auditBundle.mjs';
import { buildViteConfig } from '../vite.config';
import {
  createProductionIsolationPlugin,
  inspectRollupBundleEntries,
  isAllowedDemoBridgeEdge,
  isForbiddenProductionModule,
} from './productionIsolationPlugin';

const GUI_ROOT = resolve(fileURLToPath(new URL('..', import.meta.url)));

describe('P1-02 — Vite config server discovery isolation', () => {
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

  it('never calls server discovery or configures dev proxy during production build', () => {
    const discoverSpy = vi.fn(() => ({
      host: '127.0.0.1',
      port: 49199,
      baseUrl: 'http://127.0.0.1:49199',
      origin: 'http://127.0.0.1:49199',
      token: 'SYNTHETIC_BUILD_ISOLATION_TOKEN_0123456789',
    }));

    const config = buildViteConfig(
      { command: 'build' },
      {
        env: {
          DOCGEN_DATA_DIR: '/synthetic/private/machine/path',
          DOCGEN_SERVER_DISCOVERY_FILE: '/synthetic/private/runtime/server.json',
          DOCGEN_BACKEND_URL: 'http://127.0.0.1:49199',
        },
        discoverServer: discoverSpy,
      },
    );

    expect(discoverSpy).not.toHaveBeenCalled();
    expect(config.server).toBeUndefined();
    expect(config.build?.sourcemap).toBe(false);
  });

  it('initializes server discovery and loopback proxy exclusively during dev serve', () => {
    const discoverSpy = vi.fn(() => ({
      host: '127.0.0.1',
      port: 49199,
      baseUrl: 'http://127.0.0.1:49199',
      origin: 'http://127.0.0.1:49199',
      token: 'SYNTHETIC_DEV_SERVE_TOKEN_0123456789ABCDEF',
    }));

    const config = buildViteConfig(
      { command: 'serve' },
      {
        env: {},
        discoverServer: discoverSpy,
      },
    );

    expect(discoverSpy).toHaveBeenCalledTimes(1);
    const apiProxy = config.server?.proxy?.['/api'];
    expect(apiProxy).toBeDefined();
    expect(typeof apiProxy === 'object' && apiProxy !== null ? apiProxy.target : undefined).toBe(
      'http://127.0.0.1:49199',
    );
  });

  it('runs a real production build without leaking synthetic server.json token, port, or data dir', () => {
    const syntheticDataDir = makeTempDir('docgen-synthetic-data-dir-');
    const outDir = makeTempDir('docgen-isolated-prod-build-');
    const runtimeDir = join(syntheticDataDir, 'runtime');
    mkdirSync(runtimeDir, { recursive: true });

    const syntheticToken = 'SYNTHETIC_CANARY_TOKEN_9876543210ABCDEFGH';
    const syntheticPort = 49199;
    const discoveryFile = join(runtimeDir, 'server.json');
    writeFileSync(
      discoveryFile,
      JSON.stringify({
        format: 1,
        pid: 99999,
        host: '127.0.0.1',
        port: syntheticPort,
        token: syntheticToken,
      }),
      'utf8',
    );

    const require = createRequire(import.meta.url);
    const vitePkgPath = require.resolve('vite/package.json', { paths: [GUI_ROOT] });
    const viteBinPath = resolve(dirname(vitePkgPath), 'bin', 'vite.js');

    const buildEnv: NodeJS.ProcessEnv = { ...process.env };
    delete buildEnv.NODE_ENV;
    delete buildEnv.VITEST;
    delete buildEnv.VITEST_WORKER_ID;
    delete buildEnv.VITE_DOCGEN_DATA_MODE;
    buildEnv.DOCGEN_DATA_DIR = syntheticDataDir;
    buildEnv.DOCGEN_SERVER_DISCOVERY_FILE = discoveryFile;
    buildEnv.DOCGEN_BACKEND_URL = `http://127.0.0.1:${syntheticPort}`;

    execFileSync(process.execPath, [viteBinPath, 'build', '--outDir', outDir, '--emptyOutDir'], {
      cwd: GUI_ROOT,
      env: buildEnv,
      stdio: 'pipe',
    });

    const report = auditProductionBundle(outDir, {
      forbiddenLiterals: [syntheticToken, `127.0.0.1:${syntheticPort}`, syntheticDataDir],
    });
    expect(report.violations).toEqual([]);
    expect(report.ok).toBe(true);
  }, 45_000);
});

describe('P2-03 — Layer 2 Rollup structural isolation (non-masking, Windows & POSIX)', () => {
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

  it('allows ONLY docgenClient.ts -> ./demoClientBridge and rejects all other importers across POSIX and Windows paths', () => {
    const posixRoot = '/repo/docgen/gui';
    expect(
      isAllowedDemoBridgeEdge('./demoClientBridge', `${posixRoot}/src/services/api/docgenClient.ts`, posixRoot),
    ).toBe(true);

    // Unauthorized importer must NOT be allowed (zero stub masking).
    expect(
      isAllowedDemoBridgeEdge('./demoClientBridge', `${posixRoot}/src/features/overview/OverviewPage.tsx`, posixRoot),
    ).toBe(false);

    // Windows backslash paths must behave identically.
    const winRoot = 'C:\\repo\\docgen\\gui';
    expect(
      isAllowedDemoBridgeEdge(
        './demoClientBridge',
        `${winRoot}\\src\\services\\api\\docgenClient.ts`,
        winRoot,
      ),
    ).toBe(true);
    expect(
      isAllowedDemoBridgeEdge(
        './demoClientBridge',
        `${winRoot}\\src\\features\\tasks\\TaskDetailPage.tsx`,
        winRoot,
      ),
    ).toBe(false);
  });

  it('identifies forbidden mock/dev modules across POSIX and Windows paths while ignoring node_modules', () => {
    expect(isForbiddenProductionModule('@/services/mocks/demoFixtures', GUI_ROOT)).toBe(true);
    expect(isForbiddenProductionModule('../mocks/demoClient.ts', GUI_ROOT)).toBe(true);
    expect(isForbiddenProductionModule('../../dev/serverDiscovery', GUI_ROOT)).toBe(true);
    expect(isForbiddenProductionModule(`${GUI_ROOT}\\src\\services\\mocks\\demoFixtures.ts`, GUI_ROOT)).toBe(true);
    expect(isForbiddenProductionModule(`${GUI_ROOT}\\dev\\serverDiscovery.ts`, GUI_ROOT)).toBe(true);
    expect(isForbiddenProductionModule(`${GUI_ROOT}/src/services/api/demoClientBridge.ts`, GUI_ROOT)).toBe(true);

    // Regular production modules and node_modules packages are permitted.
    expect(isForbiddenProductionModule(`${GUI_ROOT}/src/services/api/httpClient.ts`, GUI_ROOT)).toBe(false);
    expect(isForbiddenProductionModule(`${GUI_ROOT}/node_modules/react/index.js`, GUI_ROOT)).toBe(false);
  });

  it('flags forbidden module IDs, .map assets, and inline sourceMappingURL in Rollup bundle inspection', () => {
    const violations = inspectRollupBundleEntries(
      [
        {
          type: 'chunk',
          fileName: 'assets/chunk-bad.js',
          moduleIds: [
            `${GUI_ROOT}/src/services/api/httpClient.ts`,
            `${GUI_ROOT}\\src\\services\\mocks\\demoFixtures.ts`,
          ],
          code: 'console.log(1);\n//# sourceMappingURL=data:application/json;base64,e30=',
        },
        {
          type: 'asset',
          fileName: 'assets/chunk-bad.js.map',
        },
      ],
      GUI_ROOT,
    );

    const ruleIds = violations.map((v) => v.ruleId);
    expect(ruleIds).toContain('FORBIDDEN_MODULE_IN_CHUNK');
    expect(ruleIds).toContain('NO_SOURCEMAP_DIRECTIVE');
    expect(ruleIds).toContain('NO_SOURCEMAP_ASSET');
  });

  it('fails a real Vite production build on direct, dynamic, and unauthorized demoBridge/serverDiscovery imports', async () => {
    const cases: Array<{ label: string; code: string }> = [
      {
        label: 'direct-demo-fixtures',
        code: "import { DEMO_OVERVIEW_SNAPSHOT } from '@/services/mocks/demoFixtures'; console.log(DEMO_OVERVIEW_SNAPSHOT);",
      },
      {
        label: 'dynamic-demo-fixtures',
        code: "export async function load() { return import('@/services/mocks/demoFixtures'); }",
      },
      {
        label: 'unauthorized-demo-bridge',
        code: "import { createDevDemoClient } from '@/services/api/demoClientBridge'; console.log(createDevDemoClient);",
      },
      {
        label: 'direct-server-discovery',
        code: `import { readServerDiscovery } from '${GUI_ROOT.replace(/\\/g, '/')}/dev/serverDiscovery.ts'; console.log(readServerDiscovery);`,
      },
    ];

    for (const testCase of cases) {
      const workDir = makeTempDir(`docgen-neg-build-${testCase.label}-`);
      const entryFile = join(workDir, 'entry.ts');
      const outDir = join(workDir, 'out');
      writeFileSync(entryFile, testCase.code, 'utf8');

      await expect(
        viteBuild({
          root: GUI_ROOT,
          configFile: false,
          logLevel: 'silent',
          resolve: {
            alias: {
              '@': join(GUI_ROOT, 'src'),
            },
          },
          plugins: [createProductionIsolationPlugin(GUI_ROOT)],
          build: {
            outDir,
            emptyOutDir: true,
            lib: {
              entry: entryFile,
              formats: ['es'],
            },
          },
        }),
        `Expected real Vite build to reject case "${testCase.label}"`,
      ).rejects.toThrow(/Forbidden dev\/demo/i);
    }
  }, 30_000);
});
