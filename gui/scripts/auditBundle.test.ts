// @vitest-environment node
import { mkdtempSync, mkdirSync, rmSync, symlinkSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { auditProductionBundle } from './auditBundle.mjs';
import { buildDevDemoLaunchSpec } from './devDemo.mjs';

// Authentic minimal 1x1 transparent PNG bytes (for B15 legitimate binary verification).
const VALID_PNG_BYTES = Buffer.from(
  '89504e470d0a1a0a0000000d49484452000000010000000108060000001f15c4890000000d49444154789c6360000000020001e221bc330000000049454e44ae426082',
  'hex',
);

describe('auditProductionBundle (P1-02 — Layer 3 production artifact audit B01–B28)', () => {
  const tempDirs: string[] = [];

  function createBundleDir(files: Record<string, string | Buffer>): string {
    const dir = mkdtempSync(join(tmpdir(), 'docgen-bundle-audit-test-'));
    tempDirs.push(dir);

    for (const [relPath, content] of Object.entries(files)) {
      const fullPath = join(dir, relPath);
      mkdirSync(join(fullPath, '..'), { recursive: true });
      writeFileSync(fullPath, content);
    }

    return dir;
  }

  afterEach(() => {
    for (const dir of tempDirs.splice(0)) {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it('B01 & B15 & B24: approves a clean production bundle with legitimate binary assets and reports accurate counters', () => {
    const dir = createBundleDir({
      'index.html':
        '<!doctype html><html><head><script type="module" src="/assets/index-clean.js"></script></head><body><div id="root"></div></body></html>',
      'favicon.svg': '<svg xmlns="http://www.w3.org/2000/svg"></svg>',
      'assets/logo.png': VALID_PNG_BYTES,
      'assets/index-clean.js': 'export const appMode = "live"; console.info("DocGen GUI ready");',
      'assets/index-clean.css': 'body { background: #0f1115; }',
    });

    const report = auditProductionBundle(dir);
    expect(report.ok).toBe(true);
    expect(report.violations).toEqual([]);
    expect(report.filesDiscovered).toBe(5);
    expect(report.textFilesScanned).toBe(4);
    expect(report.filesScanned).toBe(4);
    expect(report.binaryFilesClassified).toBe(1);
    expect(report.filesSkipped).toBe(1);
    expect(report.filesRejected).toBe(0);
    expect(report.unreadableFiles).toBe(0);
    expect(report.jsChunks).toBe(1);
  });

  it.each([
    ['B02', 'public-leak.json', 'DEMO_FIXTURE_PAYLOAD', '{"projectId":"proj-docgen-core"}'],
    ['B03', 'config.yaml', 'DEMO_FIXTURE_PAYLOAD', 'project: proj-docgen-core\nmode: DEMO MODE\n'],
    ['B04', 'README_NO_EXT', 'DEMO_FIXTURE_PAYLOAD', 'Demo task reference: TSK-040\n'],
    ['B05', 'notes.customtext', 'DEMO_FIXTURE_PAYLOAD', 'Fixture leak: proj-billing-api\n'],
    ['B06 (TOML)', 'settings.toml', 'DEV_SERVER_DISCOVERY_REF', 'discovery = "runtime/server.json"\n'],
    ['B06 (INI)', 'settings.ini', 'DEV_SERVER_DISCOVERY_REF', 'data_dir=DOCGEN_DATA_DIR\n'],
    ['B16 (public text)', 'robots.txt', 'DEMO_FIXTURE_PAYLOAD', 'Disallow: /proj-docgen-core\n'],
    ['B17 (nested)', 'nested/deep/extra.yml', 'DEMO_FIXTURE_PAYLOAD', 'task: EXE-108\n'],
  ])(
    '%s: inspects textual files regardless of extension (%s) and flags %s',
    (_id, relPath, expectedRule, content) => {
      const dir = createBundleDir({
        'index.html': '<!doctype html><html><body></body></html>',
        'assets/index-clean.js': 'export const ok = true;',
        [relPath]: content,
      });

      const report = auditProductionBundle(dir);
      expect(report.ok).toBe(false);
      expect(report.textFilesScanned).toBe(3);
      expect(report.filesRejected).toBeGreaterThanOrEqual(1);
      expect(report.violations.some((v) => v.file === relPath && v.ruleId === expectedRule)).toBe(
        true,
      );
    },
  );

  it('B07 & B08: rejects synthetic private key markers in .pem and unexpected extensions while allowing public certs', () => {
    const dirPem = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/index-clean.js': 'export const ok = true;',
      'cert-key.pem': '-----BEGIN PRIVATE KEY-----\nSYNTHETIC_KEY_DATA\n-----END PRIVATE KEY-----\n',
      'hidden.dat': '-----BEGIN OPENSSH PRIVATE KEY-----\nSYNTHETIC_OPENSSH\n-----END OPENSSH PRIVATE KEY-----\n',
    });

    const reportPem = auditProductionBundle(dirPem);
    expect(reportPem.ok).toBe(false);
    expect(
      reportPem.violations.some(
        (v) => v.file === 'cert-key.pem' && v.ruleId === 'PRIVATE_KEY_MATERIAL',
      ),
    ).toBe(true);
    expect(
      reportPem.violations.some(
        (v) => v.file === 'hidden.dat' && v.ruleId === 'PRIVATE_KEY_MATERIAL',
      ),
    ).toBe(true);

    // Public certificate PEM (no private key) should not trigger PRIVATE_KEY_MATERIAL.
    const dirPubCert = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/index-clean.js': 'export const ok = true;',
      'public-ca.pem': '-----BEGIN CERTIFICATE-----\nSYNTHETIC_PUBLIC_CERT\n-----END CERTIFICATE-----\n',
    });
    const reportPub = auditProductionBundle(dirPubCert);
    expect(reportPub.ok).toBe(true);
    expect(reportPub.textFilesScanned).toBe(3);
  });

  it('B09–B13 & B25: detects simple/compound provider tokens and literal Bearer headers across object, JSON, Headers.set, and Headers.append without echoing secrets', () => {
    const simpleSk = `sk-${'A'.repeat(24)}`;
    const compoundSkProj = `sk-proj-${'B'.repeat(24)}`;
    const githubPat = `github_pat_${'C'.repeat(28)}`;
    const syntheticBearer1 = 'SYNTHETIC_OBJ_BEARER_TOKEN_123456';
    const syntheticBearer2 = 'SYNTHETIC_SET_BEARER_TOKEN_123456';
    const syntheticBearer3 = 'SYNTHETIC_APP_BEARER_TOKEN_123456';

    const dir = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/index-leaks.js': [
        `const a = "${simpleSk}";`,
        `const b = "${compoundSkProj}";`,
        `const c = "${githubPat}";`,
        `const h1 = { Authorization: "Bearer ${syntheticBearer1}" };`,
        `headers.set('Authorization', 'Bearer ${syntheticBearer2}');`,
        `headers.append("authorization", "Bearer ${syntheticBearer3}");`,
      ].join('\n'),
    });

    const report = auditProductionBundle(dir);
    expect(report.ok).toBe(false);

    const providerViolation = report.violations.find((v) => v.ruleId === 'HARDCODED_PROVIDER_TOKEN');
    expect(providerViolation?.count).toBe(3);

    const bearerViolation = report.violations.find((v) => v.ruleId === 'HARDCODED_BEARER_TOKEN');
    expect(bearerViolation?.count).toBe(3);

    const serialized = JSON.stringify(report);
    for (const secret of [
      simpleSk,
      compoundSkProj,
      githubPat,
      syntheticBearer1,
      syntheticBearer2,
      syntheticBearer3,
    ]) {
      expect(serialized).not.toContain(secret);
    }
  });

  it('B14: preserves legitimate runtime authorization header construction using variables', () => {
    const dir = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/index-auth.js': [
        'export function attachAuth(headers, token) {',
        '  headers.set("Authorization", `Bearer ${token}`);',
        '  headers.append("Authorization", "Bearer " + token);',
        '  return { Authorization: "Bearer ".concat(token) };',
        '}',
      ].join('\n'),
    });

    const report = auditProductionBundle(dir);
    expect(report.ok).toBe(true);
    expect(report.violations).toEqual([]);
  });

  it('B18: fails explicitly on unreadable files instead of silently approving', () => {
    const dir = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/index-clean.js': 'export const ok = true;',
      'assets/locked.txt': 'content',
    });

    const report = auditProductionBundle(dir, {
      readFileImpl: (filePath) => {
        if (filePath.endsWith('locked.txt')) {
          const err = new Error('EACCES: permission denied');
          (err as NodeJS.ErrnoException).code = 'EACCES';
          throw err;
        }
        return Buffer.from('export const ok = true;', 'utf8');
      },
    });

    expect(report.ok).toBe(false);
    expect(report.unreadableFiles).toBe(1);
    expect(report.filesRejected).toBe(1);
    expect(
      report.violations.some((v) => v.file === 'assets/locked.txt' && v.ruleId === 'UNREADABLE_FILE'),
    ).toBe(true);
  });

  it('B19: rejects symlinks without following them and rejects unknown non-UTF8 binaries or spoofed binary extensions', () => {
    const dir = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/index-clean.js': 'export const ok = true;',
      // Unknown raw binary payload with NUL bytes (not a recognized image/font/wasm asset).
      'assets/unknown.bin': Buffer.from([0x00, 0xff, 0xfe, 0x01, 0x02, 0x00]),
      // Spoofed .png containing plain UTF-8 text with demo payload (must be caught, not skipped!).
      'assets/spoofed.png': 'proj-docgen-core secret text masquerading as png',
    });

    const outsideTarget = join(dir, 'index.html');
    const symlinkPath = join(dir, 'assets', 'escape-link.txt');
    let symlinkCreated = false;
    try {
      symlinkSync(outsideTarget, symlinkPath);
      symlinkCreated = true;
    } catch (error) {
      const code = (error as NodeJS.ErrnoException).code;
      if (process.platform !== 'win32' || code !== 'EPERM') {
        throw error;
      }
    }

    const report = auditProductionBundle(dir);
    expect(report.ok).toBe(false);
    expect(
      report.violations.some(
        (v) => v.file === 'assets/unknown.bin' && v.ruleId === 'UNSUPPORTED_BINARY_FILE',
      ),
    ).toBe(true);
    expect(
      report.violations.some(
        (v) => v.file === 'assets/spoofed.png' && v.ruleId === 'DEMO_FIXTURE_PAYLOAD',
      ),
    ).toBe(true);
    if (symlinkCreated) {
      expect(
        report.violations.some(
          (v) => v.file === 'assets/escape-link.txt' && v.ruleId === 'FORBIDDEN_SYMLINK',
        ),
      ).toBe(true);
    }
  });

  it('B20–B23 & B28: rejects sourcemaps, forbidden filenames, missing index/chunks, and detects Windows & POSIX dev paths', () => {
    const dir = createBundleDir({
      'index.html': '<!doctype html><html><body></body></html>',
      'assets/index-abc.js':
        'const a="runtime/server.json";const b="runtime\\\\server.json";\n//# sourceMappingURL=data:application/json;base64,e30=',
      'assets/index-abc.js.map': '{"version":3}',
      '.env.local': 'KEY=val',
      'private.key': 'synthetic',
    });

    const report = auditProductionBundle(dir);
    expect(report.ok).toBe(false);
    const ruleIds = report.violations.map((v) => v.ruleId);
    expect(ruleIds).toContain('FORBIDDEN_SOURCEMAP_FILE');
    expect(ruleIds).toContain('SOURCEMAP_DIRECTIVE');
    expect(ruleIds).toContain('FORBIDDEN_ENV_FILE');
    expect(ruleIds).toContain('FORBIDDEN_PRIVATE_MATERIAL_FILE');
    expect(
      report.violations.find((v) => v.ruleId === 'DEV_SERVER_DISCOVERY_REF')?.count,
    ).toBe(2);

    const missingReport = auditProductionBundle(join(tmpdir(), 'docgen-nonexistent-dist-999999'));
    expect(missingReport.ok).toBe(false);
    expect(missingReport.violations[0]?.ruleId).toBe('MISSING_DIST_DIR');

    const emptyDir = createBundleDir({ 'favicon.svg': '<svg></svg>' });
    const incompleteReport = auditProductionBundle(emptyDir);
    expect(incompleteReport.ok).toBe(false);
    expect(incompleteReport.violations.map((v) => v.ruleId)).toEqual(
      expect.arrayContaining(['MISSING_INDEX_HTML', 'MISSING_JS_CHUNKS']),
    );
  });

  describe('P1-02 residual — full Authorization header detection (B29–B48)', () => {
    const makeSyntheticBearer = (tag: string) => `${'SYNTH'}_${tag}_${'0'.repeat(12)}`;

    it.each([
      [
        'B29 (.txt full HTTP header)',
        'notes.txt',
        (tok: string) => `GET /api/v1/status HTTP/1.1\nAuthorization: Bearer ${tok}\n`,
      ],
      [
        'B30 (JS string full HTTP header)',
        'assets/index-str.js',
        (tok: string) => `export const rawHeader = "Authorization: Bearer ${tok}";`,
      ],
      [
        'B31 (JSON string full HTTP header)',
        'config.json',
        (tok: string) => JSON.stringify({ rawHeader: `Authorization: Bearer ${tok}` }),
      ],
      [
        'B32 (extensionless text file)',
        'RAW_HEADERS',
        (tok: string) => `Authorization: Bearer ${tok}\n`,
      ],
      [
        'B33 (unknown text extension)',
        'payload.customfmt',
        (tok: string) => `Authorization: Bearer ${tok}\n`,
      ],
      [
        'B34 (header and scheme capitalization variations)',
        'casing.txt',
        (tok: string) => `AuThOrIzAtIoN: bEaReR ${tok}\n`,
      ],
      [
        'B35 (spaces and tabs between components)',
        'spacing.txt',
        (tok: string) => `Authorization \t :\t  Bearer\t ${tok}\n`,
      ],
      [
        'B36 (minified JavaScript full header string)',
        'assets/index-min.js',
        (tok: string) => `const a="Authorization:Bearer ${tok}";export{a};`,
      ],
      [
        'B37 (JS object Authorization property)',
        'assets/index-obj.js',
        (tok: string) => `export const h = { Authorization: "Bearer ${tok}" };`,
      ],
      [
        'B38 (JSON Authorization property)',
        'headers.json',
        (tok: string) => JSON.stringify({ Authorization: `Bearer ${tok}` }),
      ],
      [
        'B39 (Headers.set call)',
        'assets/index-set.js',
        (tok: string) => `headers.set('Authorization', 'Bearer ${tok}');`,
      ],
      [
        'B40 (Headers.append call)',
        'assets/index-append.js',
        (tok: string) => `headers.append("authorization", "Bearer ${tok}");`,
      ],
    ])('%s: detects hardcoded Bearer token without echoing secret value', (label, relPath, build) => {
      const token = makeSyntheticBearer(label.slice(0, 3));
      const files: Record<string, string> = {
        'index.html': '<!doctype html><html><body></body></html>',
        'assets/index-clean.js': 'export const ok = true;',
      };
      files[relPath] = build(token);

      const dir = createBundleDir(files);
      const report = auditProductionBundle(dir);

      expect(report.ok).toBe(false);
      const finding = report.violations.find(
        (v) => v.file === relPath && v.ruleId === 'HARDCODED_BEARER_TOKEN',
      );
      expect(finding).toBeDefined();
      expect(finding?.category).toBe('credential');
      expect(finding?.count).toBe(1);
      // B45: synthetic credential value must never leak into serialized report.
      expect(JSON.stringify(report)).not.toContain(token);
    });

    it('B41–B43: allows dynamic runtime auth construction and isolated Authorization / Bearer words', () => {
      const dir = createBundleDir({
        'index.html': '<!doctype html><html><body></body></html>',
        'assets/index-safe.js': [
          'export const headerName = "Authorization";',
          'export const schemeName = "Bearer";',
          'export const cookieNote = "Session uses HttpOnly cookie without Authorization header";',
          'export function buildAuth(headers, runtimeToken) {',
          '  const s1 = "Authorization: Bearer " + runtimeToken;',
          '  const s2 = `Authorization: Bearer ${runtimeToken}`;',
          '  headers.set("Authorization", `Bearer ${runtimeToken}`);',
          '  headers.append("Authorization", "Bearer " + runtimeToken);',
          '  return { s1, s2, Authorization: "Bearer ".concat(runtimeToken) };',
          '}',
        ].join('\n'),
      });

      const report = auditProductionBundle(dir);
      expect(report.ok).toBe(true);
      expect(report.violations).toEqual([]);
    });

    it('B44 & B45: counts multiple distinct hardcoded headers accurately without double-counting or leaking secrets', () => {
      const tok1 = makeSyntheticBearer('M1');
      const tok2 = makeSyntheticBearer('M2');
      const tok3 = makeSyntheticBearer('M3');
      const tok4 = makeSyntheticBearer('M4');
      const dir = createBundleDir({
        'index.html': '<!doctype html><html><body></body></html>',
        'assets/index-multi.js': [
          `const a = "Authorization: Bearer ${tok1}";`,
          `const b = { Authorization: "Bearer ${tok2}" };`,
          `headers.set("Authorization", "Bearer ${tok3}");`,
          `headers.append('authorization', 'Bearer ${tok4}');`,
        ].join('\n'),
      });

      const report = auditProductionBundle(dir);
      expect(report.ok).toBe(false);
      const finding = report.violations.find(
        (v) => v.file === 'assets/index-multi.js' && v.ruleId === 'HARDCODED_BEARER_TOKEN',
      );
      expect(finding?.count).toBe(4);
      const serialized = JSON.stringify(report);
      for (const tok of [tok1, tok2, tok3, tok4]) {
        expect(serialized).not.toContain(tok);
      }
    });

    it('B46: scans a large textual file within the size limit efficiently without ReDoS and detects trailing header', () => {
      const tok = makeSyntheticBearer('LARGE');
      const padding = 'const okLine = "Authorization without hardcoded secret value";\n'.repeat(25_000);
      const largeContent = `${padding}export const leaked = "Authorization: Bearer ${tok}";\n`;
      expect(Buffer.byteLength(largeContent, 'utf8')).toBeGreaterThan(1_000_000);

      const dir = createBundleDir({
        'index.html': '<!doctype html><html><body></body></html>',
        'assets/index-large.js': largeContent,
      });

      const started = Date.now();
      const report = auditProductionBundle(dir);
      const elapsedMs = Date.now() - started;

      expect(elapsedMs).toBeLessThan(5_000);
      expect(report.ok).toBe(false);
      const finding = report.violations.find(
        (v) => v.file === 'assets/index-large.js' && v.ruleId === 'HARDCODED_BEARER_TOKEN',
      );
      expect(finding?.count).toBe(1);
      expect(JSON.stringify(report)).not.toContain(tok);
    });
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
