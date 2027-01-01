// @vitest-environment node
import { spawnSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import {
  evaluateNpmAuditPolicy,
  formatNpmAuditMarkdown,
  invokeNpmAudit,
  parseNpmAuditJson,
  resolveNpmLaunchSpec,
} from './runNpmAudit.mjs';

const tempDirs: string[] = [];

function createTempDir(prefix = 'docgen-npm-audit-'): string {
  const dir = mkdtempSync(join(tmpdir(), prefix));
  tempDirs.push(dir);
  return dir;
}

afterEach(() => {
  while (tempDirs.length > 0) {
    const dir = tempDirs.pop();
    if (dir) {
      rmSync(dir, { recursive: true, force: true });
    }
  }
});

describe('runNpmAudit (P1-01 & P2-04 cross-platform npm audit invocation, N01–N25)', () => {
  describe('resolveNpmLaunchSpec — shell-free Node + npm-cli.js resolution (N01–N07)', () => {
    it('N01 & N04 & N05: resolves Windows node.exe + npm-cli.js (including paths with spaces) without invoking npm.cmd', () => {
      const winExecPath = 'C:\\Program Files\\nodejs\\node.exe';
      const winNpmCli = 'C:\\Program Files\\nodejs\\node_modules\\npm\\bin\\npm-cli.js';
      const existing = new Set([winNpmCli]);

      const withExecPath = resolveNpmLaunchSpec(['--omit=dev'], {
        platform: 'win32',
        execPath: winExecPath,
        env: { npm_execpath: winNpmCli },
        isFileSync: (p: string) => existing.has(p),
      });

      expect(withExecPath.ok).toBe(true);
      if (withExecPath.ok) {
        expect(withExecPath.command).toBe(winExecPath);
        expect(withExecPath.command).not.toMatch(/npm\.cmd/i);
        expect(withExecPath.args).toEqual([winNpmCli, 'audit', '--json', '--omit=dev']);
      }

      // N06 on Windows: when npm_execpath is absent (direct `node scripts/runNpmAudit.mjs`),
      // resolves sibling node_modules/npm/bin/npm-cli.js under the Node directory.
      const withoutExecPath = resolveNpmLaunchSpec([], {
        platform: 'win32',
        execPath: winExecPath,
        env: {},
        isFileSync: (p: string) => existing.has(p),
      });

      expect(withoutExecPath.ok).toBe(true);
      if (withoutExecPath.ok) {
        expect(withoutExecPath.command).toBe(winExecPath);
        expect(withoutExecPath.args).toEqual([winNpmCli, 'audit', '--json']);
      }
    });

    it('N02 & N03 & N06: resolves Linux and macOS npm-cli.js with and without npm_execpath', () => {
      const linuxExec = '/opt/node 22/bin/node';
      const linuxNpmCli = '/opt/node 22/lib/node_modules/npm/bin/npm-cli.js';
      const macExec = '/Users/dev/Library/Application Support/node/bin/node';
      const macNpmCli = '/Users/dev/Library/Application Support/node/lib/node_modules/npm/bin/npm-cli.js';

      const linuxRes = resolveNpmLaunchSpec(['--omit=dev'], {
        platform: 'linux',
        execPath: linuxExec,
        env: {},
        isFileSync: (p: string) => p === linuxNpmCli,
      });
      expect(linuxRes.ok).toBe(true);
      if (linuxRes.ok) {
        expect(linuxRes.command).toBe(linuxExec);
        expect(linuxRes.args).toEqual([linuxNpmCli, 'audit', '--json', '--omit=dev']);
      }

      const macRes = resolveNpmLaunchSpec([], {
        platform: 'darwin',
        execPath: macExec,
        env: { npm_execpath: macNpmCli },
        isFileSync: (p: string) => p === macNpmCli,
      });
      expect(macRes.ok).toBe(true);
      if (macRes.ok) {
        expect(macRes.command).toBe(macExec);
        expect(macRes.args).toEqual([macNpmCli, 'audit', '--json']);
      }
    });

    it('N07 & N22: rejects missing, non-JS, or non-npm entrypoints without leaking raw untrusted paths', () => {
      const secretPath = '/home/private-user/secret-token-999/evil.cmd';
      const invalidCmd = resolveNpmLaunchSpec([], {
        platform: 'win32',
        execPath: 'C:\\nodejs\\node.exe',
        env: { npm_execpath: secretPath },
        isFileSync: () => true,
      });
      expect(invalidCmd.ok).toBe(false);
      if (!invalidCmd.ok) {
        expect(invalidCmd.reason).toBe('INVALID_NPM_ENTRYPOINT');
        expect(invalidCmd.message).not.toContain('private-user');
        expect(invalidCmd.message).not.toContain('secret-token-999');
      }

      const missingFile = resolveNpmLaunchSpec([], {
        platform: 'linux',
        execPath: '/opt/node/bin/node',
        env: { npm_execpath: '/opt/node/lib/node_modules/npm/bin/npm-cli.js' },
        isFileSync: () => false,
      });
      expect(missingFile.ok).toBe(false);
      if (!missingFile.ok) {
        expect(missingFile.reason).toBe('INVALID_NPM_ENTRYPOINT');
      }

      const notFoundFallback = resolveNpmLaunchSpec([], {
        platform: 'win32',
        execPath: 'C:\\custom-node\\node.exe',
        env: {},
        isFileSync: () => false,
      });
      expect(notFoundFallback.ok).toBe(false);
      if (!notFoundFallback.ok) {
        expect(notFoundFallback.reason).toBe('NPM_ENTRYPOINT_NOT_FOUND');
      }
    });
  });

  describe('parseNpmAuditJson & evaluateNpmAuditPolicy (N09–N17, N20, N22, N25)', () => {
    it('N09 & N10: parses clean 0-vulnerability production and full payloads and exits 0', () => {
      const payload = JSON.stringify({
        metadata: {
          vulnerabilities: { info: 0, low: 0, moderate: 0, high: 0, critical: 0, total: 0 },
          dependencies: { prod: 41, dev: 363, total: 404 },
        },
      });
      const prod = parseNpmAuditJson(payload, 0);
      const all = parseNpmAuditJson(payload, 0);

      expect(prod.ok).toBe(true);
      expect(all.ok).toBe(true);
      if (prod.ok) {
        expect(prod.blocking).toBe(0);
        expect(prod.counts.total).toBe(0);
        expect(prod.dependencies.prod).toBe(41);
      }
      expect(evaluateNpmAuditPolicy(all, prod).exitCode).toBe(0);
    });

    it('N11–N13 & N20: blocks high and critical (exit 1) while allowing moderate-only (exit 0)', () => {
      const clean = parseNpmAuditJson(
        JSON.stringify({
          metadata: { vulnerabilities: { info: 0, low: 0, moderate: 0, high: 0, critical: 0, total: 0 } },
        }),
        0,
      );
      const highOnly = parseNpmAuditJson(
        JSON.stringify({
          metadata: { vulnerabilities: { info: 0, low: 0, moderate: 0, high: 1, critical: 0, total: 1 } },
        }),
        1,
      );
      const criticalOnly = parseNpmAuditJson(
        JSON.stringify({
          metadata: { vulnerabilities: { info: 0, low: 0, moderate: 0, high: 0, critical: 1, total: 1 } },
        }),
        1,
      );
      const moderateOnly = parseNpmAuditJson(
        JSON.stringify({
          metadata: { vulnerabilities: { info: 0, low: 1, moderate: 2, high: 0, critical: 0, total: 3 } },
        }),
        1,
      );

      expect(evaluateNpmAuditPolicy(highOnly, clean).exitCode).toBe(1);
      expect(evaluateNpmAuditPolicy(criticalOnly, clean).exitCode).toBe(1);
      expect(evaluateNpmAuditPolicy(moderateOnly, clean).exitCode).toBe(0);
    });

    it('N14–N17 & N20 & N22: classifies registry outage, invalid/incomplete/empty JSON, and abnormal exit codes as operational error (exit 2) without leaking raw content', () => {
      const syntheticSecret = 'SYNTH_ERR_SECRET_0000000000';
      const registryDown = parseNpmAuditJson(
        JSON.stringify({
          error: { code: 'ENOTFOUND', summary: `request failed with ${syntheticSecret}` },
        }),
        1,
      );
      expect(registryDown.ok).toBe(false);
      if (!registryDown.ok) {
        expect(registryDown.reason).toBe('AUDIT_SERVICE_UNAVAILABLE');
        expect(registryDown.message).not.toContain(syntheticSecret);
      }
      expect(evaluateNpmAuditPolicy(registryDown, registryDown).exitCode).toBe(2);

      const empty = parseNpmAuditJson('', 1);
      expect(empty.ok).toBe(false);
      expect(evaluateNpmAuditPolicy(empty, empty).exitCode).toBe(2);

      const malformed = parseNpmAuditJson(`{broken ${syntheticSecret}`, 1);
      expect(malformed.ok).toBe(false);
      if (!malformed.ok) {
        expect(malformed.reason).toBe('INVALID_AUDIT_JSON');
        expect(malformed.message).not.toContain(syntheticSecret);
      }

      const missingMeta = parseNpmAuditJson(JSON.stringify({ vulnerabilities: {} }), 0);
      expect(missingMeta.ok).toBe(false);
      if (!missingMeta.ok) {
        expect(missingMeta.reason).toBe('MISSING_AUDIT_METADATA');
      }

      // Abnormal exit status (e.g. exit code 2 or exit 1 with 0 vulnerabilities) must NOT pass!
      const abnormalExit = parseNpmAuditJson(
        JSON.stringify({
          metadata: { vulnerabilities: { info: 0, low: 0, moderate: 0, high: 0, critical: 0, total: 0 } },
        }),
        2,
      );
      expect(abnormalExit.ok).toBe(false);
      if (!abnormalExit.ok) {
        expect(abnormalExit.reason).toBe('AUDIT_ABNORMAL_EXIT');
      }

      const exitMismatch = parseNpmAuditJson(
        JSON.stringify({
          metadata: { vulnerabilities: { info: 0, low: 0, moderate: 0, high: 0, critical: 0, total: 0 } },
        }),
        1,
      );
      expect(exitMismatch.ok).toBe(false);
      if (!exitMismatch.ok) {
        expect(exitMismatch.reason).toBe('AUDIT_EXIT_STATUS_MISMATCH');
      }
    });

    it('N25: formats sanitized counts-only markdown compatible with GITHUB_STEP_SUMMARY', () => {
      const prod = parseNpmAuditJson(
        JSON.stringify({
          metadata: { vulnerabilities: { info: 0, low: 0, moderate: 0, high: 0, critical: 0, total: 0 } },
        }),
        0,
      );
      const all = parseNpmAuditJson(
        JSON.stringify({
          metadata: { vulnerabilities: { info: 0, low: 0, moderate: 1, high: 0, critical: 0, total: 1 } },
        }),
        1,
      );

      const md = formatNpmAuditMarkdown(all, prod);
      expect(md).toContain('## Frontend npm Dependency Audit (counts only)');
      expect(md).toContain('Production (`--omit=dev`)');
      expect(md).toContain('All (`prod + dev`)');
      expect(md).toContain('| 0 | 0 | 0 | 0 | 0 | 0 | PASS |');
      expect(md).toContain('| 0 | 0 | 1 | 0 | 0 | 1 | PASS |');
    });
  });

  describe('invokeNpmAudit — real child-process spawning, spaces, errors, signals, and timeouts (N04, N08, N18, N19, N21, N23, N24)', () => {
    it('N04 & N21: spawns a real Node child process against a synthetic npm-cli.js inside a path with spaces and preserves --omit=dev and --json', () => {
      const root = createTempDir('docgen npm audit spaces ');
      const binDir = join(root, 'Program Files', 'nodejs', 'node_modules', 'npm', 'bin');
      mkdirSync(binDir, { recursive: true });
      const fakeNpmCli = join(binDir, 'npm-cli.js');
      writeFileSync(
        fakeNpmCli,
        [
          'const args = process.argv.slice(2);',
          'if (args[0] !== "audit" || !args.includes("--json") || !args.includes("--omit=dev")) {',
          '  process.stderr.write("unexpected args");',
          '  process.exit(2);',
          '}',
          'process.stdout.write(JSON.stringify({',
          '  metadata: {',
          '    vulnerabilities: { info: 0, low: 0, moderate: 0, high: 0, critical: 0, total: 0 },',
          '    dependencies: { prod: 41, dev: 0, total: 41 }',
          '  }',
          '}));',
        ].join('\n'),
        'utf8',
      );

      const res = invokeNpmAudit(['--omit=dev'], {
        env: { ...process.env, npm_execpath: fakeNpmCli },
      });

      expect(res.ok).toBe(true);
      if (res.ok) {
        expect(res.counts.total).toBe(0);
        expect(res.dependencies.prod).toBe(41);
      }
    });

    it('N08 & N18 & N19: classifies spawn failure, signal interruption, and timeout cleanly without hanging or leaking secrets', () => {
      const spawnFail = invokeNpmAudit([], {
        resolveSpec: () => ({
          ok: true,
          command: process.execPath,
          args: ['npm-cli.js', 'audit', '--json'],
        }),
        spawnSyncImpl: () => ({
          error: Object.assign(new Error('spawnSync EINVAL /secret/path'), { code: 'EINVAL' }),
          status: null,
          signal: null,
          stdout: '',
          stderr: '',
        }),
      });
      expect(spawnFail.ok).toBe(false);
      if (!spawnFail.ok) {
        expect(spawnFail.reason).toBe('AUDIT_EXECUTION_FAILED');
        expect(spawnFail.message).toContain('EINVAL');
        expect(spawnFail.message).not.toContain('/secret/path');
      }

      const interrupted = invokeNpmAudit([], {
        resolveSpec: () => ({
          ok: true,
          command: process.execPath,
          args: ['npm-cli.js', 'audit', '--json'],
        }),
        spawnSyncImpl: () => ({
          error: undefined,
          status: null,
          signal: 'SIGTERM',
          stdout: JSON.stringify({
            metadata: { vulnerabilities: { info: 0, low: 0, moderate: 0, high: 0, critical: 0, total: 0 } },
          }),
          stderr: '',
        }),
      });
      expect(interrupted.ok).toBe(false);
      if (!interrupted.ok) {
        expect(interrupted.reason).toBe('AUDIT_PROCESS_INTERRUPTED');
      }

      // Real child-process timeout test against a controlled synthetic npm-cli.js (fast 150ms timeout).
      const root = createTempDir('docgen-timeout-');
      const slowCli = join(root, 'npm-cli.js');
      writeFileSync(slowCli, 'setTimeout(() => {}, 5000);', 'utf8');

      const timedOut = invokeNpmAudit([], {
        env: { ...process.env, npm_execpath: slowCli },
        timeoutMs: 150,
      });
      expect(timedOut.ok).toBe(false);
      if (!timedOut.ok) {
        expect(timedOut.reason).toBe('AUDIT_TIMEOUT');
      }
    });

    it('N01–N03 & N23–N24: resolves and executes the real active host npm-cli.js via process.execPath without shell or EINVAL', () => {
      const spec = resolveNpmLaunchSpec(['--omit=dev']);
      expect(spec.ok).toBe(true);
      if (!spec.ok) return;

      expect(spec.command).toBe(process.execPath);
      expect(spec.args[0]).toMatch(/npm-cli\.[cm]?js$/i);

      // Actually spawn the resolved Node + npm-cli.js with `--version` (offline, zero network)
      // proving real process creation works on Windows, Linux, and macOS without EINVAL.
      const versionCheck = spawnSync(spec.command, [spec.args[0], '--version'], {
        encoding: 'utf8',
        shell: false,
        timeout: 15_000,
      });
      expect(versionCheck.error).toBeUndefined();
      expect(versionCheck.status).toBe(0);
      expect(versionCheck.stdout.trim()).toMatch(/^\d+\.\d+\.\d+/);
    });
  });
});
