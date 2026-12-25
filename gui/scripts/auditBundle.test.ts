// @vitest-environment node
import { mkdtempSync, mkdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { auditProductionBundle } from './auditBundle.mjs';
import { buildDevDemoLaunchSpec } from './devDemo.mjs';
import { buildSanitizedCiSummary } from './writeCiSummary.mjs';

describe('auditProductionBundle (Layer 3 production artifact audit)', () => {
  const tempDirs: string[] = [];

  function createBundleDir(files: Record<string, string>): string {
    const dir = mkdtempSync(join(tmpdir(), 'docgen-bundle-audit-test-'));
    tempDirs.push(dir);

    for (const [relPath, content] of Object.entries(files)) {
      const fullPath = join(dir, relPath);
      mkdirSync(join(fullPath, '..'), { recursive: true });
      writeFileSync(fullPath, content, 'utf8');
    }

    return dir;
  }

  afterEach(() => {
    for (const dir of tempDirs.splice(0)) {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it('approves a clean production bundle without demo data, dev proxy refs, sourcemaps, or secrets', () => {
    const dir = createBundleDir({
      'index.html':
        '<!doctype html><html><head><script type="module" src="/assets/index-clean.js"></script></head><body><div id="root"></div></body></html>',
      'favicon.svg': '<svg xmlns="http://www.w3.org/2000/svg"></svg>',
      'assets/index-clean.js': 'export const appMode = "live"; console.info("DocGen GUI ready");',
      'assets/index-clean.css': 'body { background: #0f1115; }',
    });

    const report = auditProductionBundle(dir);
    expect(report.ok).toBe(true);
    expect(report.filesScanned).toBe(4);
    expect(report.jsChunks).toBe(1);
    expect(report.violations).toEqual([]);
  });

  it('rejects minified demo fixture payloads and demo UI markers (regression for 2a04def baseline)', () => {
    const dir = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/index-legacy.js':
        'const a={id:"proj-docgen-core",task:"TSK-040",exec:"EXE-108",doc:"DOC-001"};const b="DEMO MODE";const c="VITE_DOCGEN_DATA_MODE";',
    });

    const report = auditProductionBundle(dir);
    expect(report.ok).toBe(false);
    const ruleIds = report.violations.map((v) => v.ruleId);
    expect(ruleIds).toContain('DEMO_FIXTURE_PAYLOAD');
    expect(ruleIds).toContain('DEMO_MODE_UI_LABEL');
    expect(ruleIds).toContain('DEMO_MODE_ENV_VAR');
  });

  it('rejects dev-only server discovery references in both POSIX and Windows path formats', () => {
    const dir = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/chunk-extra.js':
        'const p1="runtime/server.json";const p2="runtime\\\\server.json";const e="DOCGEN_DATA_DIR";',
    });

    const report = auditProductionBundle(dir);
    expect(report.ok).toBe(false);
    expect(report.violations).toEqual(
      expect.arrayContaining([
        expect.objectContaining({
          file: 'assets/chunk-extra.js',
          ruleId: 'DEV_SERVER_DISCOVERY_REF',
          category: 'dev-only',
          count: 3,
        }),
      ]),
    );
  });

  it('rejects external .map files and inline base64 sourceMappingURL directives', () => {
    const dir = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/index-abc.js':
        'export const x = 1;\n//# sourceMappingURL=data:application/json;base64,eyJ2ZXJzaW9uIjozfQ==',
      'assets/index-abc.js.map': '{"version":3,"sources":["src/main.tsx"]}',
    });

    const report = auditProductionBundle(dir);
    expect(report.ok).toBe(false);
    const ruleIds = report.violations.map((v) => v.ruleId);
    expect(ruleIds).toContain('FORBIDDEN_SOURCEMAP_FILE');
    expect(ruleIds).toContain('SOURCEMAP_DIRECTIVE');
  });

  it('rejects forbidden files copied from public/ such as .env, server.json, or tainted JSON assets', () => {
    const dir = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/index-abc.js': 'export const ok = true;',
      '.env.local': 'SECRET=synthetic',
      'runtime/server.json': '{"host":"127.0.0.1"}',
      'public-leak.json': '{"projectId":"proj-billing-api"}',
    });

    const report = auditProductionBundle(dir);
    expect(report.ok).toBe(false);
    const ruleIds = report.violations.map((v) => v.ruleId);
    expect(ruleIds).toContain('FORBIDDEN_ENV_FILE');
    expect(ruleIds).toContain('FORBIDDEN_SERVER_DISCOVERY_FILE');
    expect(ruleIds).toContain('DEMO_FIXTURE_PAYLOAD');
  });

  it('rejects hardcoded credentials and synthetic canary literals without leaking raw values in violation reports', () => {
    const syntheticBearer = 'SYNTHETIC_TEST_TOKEN_0123456789abcdef';
    const syntheticProviderToken = `ghp_${'A'.repeat(24)}`;
    const dir = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/index-abc.js': [
        `const h = "Authorization: Bearer ${syntheticBearer}";`,
        `const t = "${syntheticProviderToken}";`,
        'const k = "-----BEGIN PRIVATE KEY-----";',
      ].join('\n'),
    });

    const report = auditProductionBundle(dir, {
      forbiddenLiterals: [syntheticBearer],
    });
    expect(report.ok).toBe(false);

    const ruleIds = report.violations.map((v) => v.ruleId);
    expect(ruleIds).toContain('HARDCODED_BEARER_TOKEN');
    expect(ruleIds).toContain('HARDCODED_PROVIDER_TOKEN');
    expect(ruleIds).toContain('PRIVATE_KEY_MATERIAL');
    expect(ruleIds).toContain('FORBIDDEN_CANARY_1');

    const serializedReport = JSON.stringify(report);
    expect(serializedReport).not.toContain(syntheticBearer);
    expect(serializedReport).not.toContain(syntheticProviderToken);
  });

  it('rejects missing dist directories, missing index.html, and missing JS chunks', () => {
    const missingReport = auditProductionBundle(join(tmpdir(), 'docgen-nonexistent-dist-999999'));
    expect(missingReport.ok).toBe(false);
    expect(missingReport.violations[0]?.ruleId).toBe('MISSING_DIST_DIR');

    const emptyDir = createBundleDir({
      'favicon.svg': '<svg></svg>',
    });
    const incompleteReport = auditProductionBundle(emptyDir);
    expect(incompleteReport.ok).toBe(false);
    const ruleIds = incompleteReport.violations.map((v) => v.ruleId);
    expect(ruleIds).toContain('MISSING_INDEX_HTML');
    expect(ruleIds).toContain('MISSING_JS_CHUNKS');
  });
});

describe('buildDevDemoLaunchSpec (cross-platform dev:demo launcher)', () => {
  it('builds a shell-free Node launch specification with VITE_DOCGEN_DATA_MODE=demo', () => {
    const spec = buildDevDemoLaunchSpec(
      ['--port', '5179', '--strictPort'],
      { PATH: '/usr/bin', EXISTING_VAR: 'keep' },
      '/custom/node',
    );

    expect(spec.command).toBe('/custom/node');
    expect(spec.args[0]).toMatch(/vite[/\\]bin[/\\]vite\.js$/);
    expect(spec.args.slice(1)).toEqual(['--port', '5179', '--strictPort']);
    expect(spec.env.VITE_DOCGEN_DATA_MODE).toBe('demo');
    expect(spec.env.EXISTING_VAR).toBe('keep');
  });
});

describe('buildSanitizedCiSummary (P2-04 counts-only CI step summary)', () => {
  const tempDirs: string[] = [];

  afterEach(() => {
    for (const dir of tempDirs.splice(0)) {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it('emits aggregate test counts, isolation autotest status, and coverage percentages without failure messages or stack traces', () => {
    const dir = mkdtempSync(join(tmpdir(), 'docgen-ci-summary-test-'));
    tempDirs.push(dir);
    const resultsFile = join(dir, 'vitest-results.json');
    const coverageFile = join(dir, 'coverage-summary.json');

    const sensitiveDetail = 'SYNTHETIC_STACK_TRACE_SECRET_VALUE_DO_NOT_ECHO';
    writeFileSync(
      resultsFile,
      JSON.stringify({
        numTotalTestSuites: 31,
        numPassedTestSuites: 30,
        numFailedTestSuites: 1,
        numTotalTests: 235,
        numPassedTests: 234,
        numFailedTests: 1,
        numPendingTests: 0,
        testResults: [
          {
            name: '/repo/gui/scripts/auditBundle.test.ts',
            status: 'passed',
            assertionResults: [{ status: 'passed' }, { status: 'passed' }],
          },
          {
            name: '/repo/gui/dev/productionIsolation.test.ts',
            status: 'failed',
            message: `Error: ${sensitiveDetail}`,
            assertionResults: [
              { status: 'failed', failureMessages: [`AssertionError: ${sensitiveDetail}`] },
            ],
          },
        ],
      }),
      'utf8',
    );

    writeFileSync(
      coverageFile,
      JSON.stringify({
        total: {
          lines: { total: 1000, covered: 870, pct: 87.0 },
          statements: { total: 1000, covered: 870, pct: 87.0 },
          functions: { total: 100, covered: 75, pct: 75.0 },
          branches: { total: 200, covered: 155, pct: 77.5 },
        },
      }),
      'utf8',
    );

    const summary = buildSanitizedCiSummary(resultsFile, coverageFile);
    expect(summary).toContain('30 / 31 passed (1 failed)');
    expect(summary).toContain('234 / 235 passed (1 failed, 0 skipped)');
    expect(summary).toContain('`auditBundle.test.ts` | passed | 2 / 2');
    expect(summary).toContain('`productionIsolation.test.ts` | failed | 0 / 1');
    expect(summary).toContain('| lines | 870 | 1000 | 87.00% |');
    expect(summary).not.toContain(sensitiveDetail);
  });
});

