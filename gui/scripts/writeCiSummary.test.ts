// @vitest-environment node
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { buildSanitizedCiSummary, generateSanitizedCiSummary } from './writeCiSummary.mjs';

const tempDirs: string[] = [];

function createTempDir(prefix = 'docgen-ci-summary-'): string {
  const dir = mkdtempSync(join(tmpdir(), prefix));
  tempDirs.push(dir);
  return dir;
}

function writeJson(dir: string, filename: string, value: unknown): string {
  const filePath = join(dir, filename);
  writeFileSync(filePath, JSON.stringify(value, null, 2), 'utf8');
  return filePath;
}

function makeAssertion(status: string, extra: Record<string, unknown> = {}) {
  return {
    ancestorTitles: ['Suite'],
    fullName: 'Suite case',
    status,
    title: 'case',
    failureMessages: [],
    ...extra,
  };
}

function makeFileResult(
  name: string,
  status: string,
  assertionStatuses: string[],
  extra: Record<string, unknown> = {},
) {
  return {
    name,
    status,
    message: '',
    assertionResults: assertionStatuses.map((s) => makeAssertion(s)),
    ...extra,
  };
}

afterEach(() => {
  while (tempDirs.length > 0) {
    const dir = tempDirs.pop();
    if (dir) {
      rmSync(dir, { recursive: true, force: true });
    }
  }
});

describe('writeCiSummary — P2-03 physical test file counting and sanitization (S01-S15)', () => {
  it('S01: reports 1 physical file and 1 suite accurately when counts match', () => {
    const dir = createTempDir();
    const resultsPath = writeJson(dir, 'results.json', {
      numTotalTestSuites: 1,
      numPassedTestSuites: 1,
      numFailedTestSuites: 0,
      numPendingTestSuites: 0,
      numTotalTests: 2,
      numPassedTests: 2,
      numFailedTests: 0,
      numPendingTests: 0,
      numTodoTests: 0,
      success: true,
      testResults: [makeFileResult('/repo/gui/src/a.test.ts', 'passed', ['passed', 'passed'])],
    });

    const summary = buildSanitizedCiSummary(resultsPath, null);
    expect(summary).toContain('| Test files | 1 / 1 passed (0 failed) |');
    expect(summary).toContain('| Test suites | 1 / 1 passed (0 failed) |');
    expect(summary).toContain('| Tests | 2 / 2 passed (0 failed, 0 skipped) |');
  });

  it('S02-S04: counts physical files from testResults instead of recursive describe suites', () => {
    const dir = createTempDir();
    // 3 physical files containing 11 nested describe() suites — reproduces Codex P2-03 bug
    const resultsPath = writeJson(dir, 'results.json', {
      numTotalTestSuites: 11,
      numPassedTestSuites: 11,
      numFailedTestSuites: 0,
      numPendingTestSuites: 0,
      numTotalTests: 9,
      numPassedTests: 9,
      numFailedTests: 0,
      numPendingTests: 0,
      numTodoTests: 0,
      success: true,
      testResults: [
        makeFileResult('/repo/gui/src/first.test.ts', 'passed', ['passed', 'passed', 'passed']),
        makeFileResult('/repo/gui/src/second.test.ts', 'passed', ['passed', 'passed', 'passed']),
        makeFileResult('/repo/gui/src/third.test.ts', 'passed', ['passed', 'passed', 'passed']),
      ],
    });

    const summary = buildSanitizedCiSummary(resultsPath, null);
    expect(summary).toContain('| Test files | 3 / 3 passed (0 failed) |');
    expect(summary).not.toContain('| Test files | 11 / 11 passed');
    expect(summary).toContain('| Test suites | 11 / 11 passed (0 failed) |');
    expect(summary).toContain('| Tests | 9 / 9 passed (0 failed, 0 skipped) |');
  });

  it('S05-S08: distinguishes passed, failed, skipped, and zero-assertion/unknown files without promoting them to passed', () => {
    const dir = createTempDir();
    const resultsPath = writeJson(dir, 'results.json', {
      numTotalTestSuites: 12,
      numPassedTestSuites: 7,
      numFailedTestSuites: 2,
      numPendingTestSuites: 3,
      numTotalTests: 7,
      numPassedTests: 3,
      numFailedTests: 2,
      numPendingTests: 2,
      numTodoTests: 0,
      success: false,
      testResults: [
        // Passed physical file
        makeFileResult('/repo/gui/src/ok.test.ts', 'passed', ['passed', 'passed']),
        // Failed physical file
        makeFileResult('/repo/gui/src/bad.test.ts', 'failed', ['passed', 'failed']),
        // File whose top-level status claims passed but contains a failed assertion -> MUST count as failed
        makeFileResult('/repo/gui/src/inconsistent.test.ts', 'passed', ['failed']),
        // Explicitly skipped physical file
        makeFileResult('/repo/gui/src/skipped.test.ts', 'skipped', ['pending', 'pending']),
        // Zero-assertion file claiming passed -> MUST NOT count as passed
        makeFileResult('/repo/gui/src/empty.test.ts', 'passed', []),
        // Unknown status file -> MUST NOT count as passed
        makeFileResult('/repo/gui/src/unknown.test.ts', 'interrupted', ['passed']),
      ],
    });

    const summary = buildSanitizedCiSummary(resultsPath, null);
    // 6 total physical files: 1 passed, 2 failed, 1 skipped, 2 unreported/inconclusive
    expect(summary).toContain(
      '| Test files | 1 / 6 passed (2 failed, 1 skipped, 2 unreported) |',
    );
    expect(summary).toContain('| Test suites | 7 / 12 passed (2 failed, 3 skipped) |');
    expect(summary).toContain('| Tests | 3 / 7 passed (2 failed, 2 skipped) |');
  });

  it('S09: emits an explicit sanitized warning instead of fake pass counts when results JSON is missing', () => {
    const dir = createTempDir();
    const missingPath = join(dir, 'does-not-exist.json');

    const summary = buildSanitizedCiSummary(missingPath, null);
    expect(summary).toMatch(/unavailable|not found/i);
    expect(summary).not.toContain('0 / 0 passed');
    expect(summary).not.toContain(missingPath);
  });

  it('S10: handles malformed or incomplete Vitest JSON safely without crashing or echoing raw content', () => {
    const dir = createTempDir();
    const syntheticToken = 'SYNTHETIC_MALFORMED_SECRET_987654321';
    const brokenPath = join(dir, 'broken.json');
    writeFileSync(brokenPath, `{ "secret": "${syntheticToken}", "testResults": [`, 'utf8');

    const malformedSummary = buildSanitizedCiSummary(brokenPath, null);
    expect(malformedSummary).toMatch(/invalid|could not be parsed|malformed/i);
    expect(malformedSummary).not.toContain(syntheticToken);
    expect(malformedSummary).not.toContain('0 / 0 passed');

    // Structurally valid JSON missing required `testResults` array
    const incompletePath = writeJson(dir, 'incomplete.json', {
      numTotalTestSuites: 5,
      numPassedTestSuites: 5,
    });
    const incompleteSummary = buildSanitizedCiSummary(incompletePath, null);
    expect(incompleteSummary).toMatch(/invalid|incomplete|missing.*testResults/i);
    expect(incompleteSummary).not.toContain('5 / 5 passed');
  });

  it('S11-S12: renders V8 coverage metrics when available and notes unavailability cleanly when absent', () => {
    const dir = createTempDir();
    const resultsPath = writeJson(dir, 'results.json', {
      numTotalTestSuites: 1,
      numPassedTestSuites: 1,
      numFailedTestSuites: 0,
      numTotalTests: 1,
      numPassedTests: 1,
      numFailedTests: 0,
      numPendingTests: 0,
      testResults: [makeFileResult('/repo/gui/src/ok.test.ts', 'passed', ['passed'])],
    });
    const covPath = writeJson(dir, 'coverage-summary.json', {
      total: {
        lines: { covered: 820, total: 1000, pct: 82.0 },
        statements: { covered: 810, total: 1000, pct: 81.0 },
        functions: { covered: 155, total: 200, pct: 77.5 },
        branches: { covered: 355, total: 500, pct: 71.0 },
      },
    });

    const withCov = buildSanitizedCiSummary(resultsPath, covPath);
    expect(withCov).toContain('### V8 Code Coverage');
    expect(withCov).toContain('| lines | 820 | 1000 | 82.00% |');
    expect(withCov).toContain('| branches | 355 | 500 | 71.00% |');

    const withoutCov = buildSanitizedCiSummary(resultsPath, join(dir, 'missing-cov.json'));
    expect(withoutCov).toContain('V8 code coverage summary unavailable');
    expect(withoutCov).not.toContain('NaN');
  });

  it('S13: never echoes synthetic secrets, stack traces, test titles, or raw failure messages', () => {
    const dir = createTempDir();
    const secretBearer = 'Bearer SYNTHETIC_CI_SECRET_TOKEN_1122334455';
    const secretProvider = 'sk-proj-SYNTHETICCISECRET998877665544332211';
    const secretPem = '-----BEGIN PRIVATE KEY-----';

    const resultsPath = writeJson(dir, 'results.json', {
      numTotalTestSuites: 2,
      numPassedTestSuites: 1,
      numFailedTestSuites: 1,
      numTotalTests: 2,
      numPassedTests: 1,
      numFailedTests: 1,
      numPendingTests: 0,
      testResults: [
        makeFileResult(
          '/home/private-user/secret-checkout/gui/src/auth.test.ts',
          'failed',
          ['passed', 'failed'],
          {
            message: `Error with ${secretBearer} and ${secretPem}`,
            assertionResults: [
              makeAssertion('passed', { title: `ok ${secretProvider}` }),
              makeAssertion('failed', {
                title: `failed ${secretBearer}`,
                failureMessages: [
                  `AssertionError: leaked ${secretBearer}\n${secretProvider}\n${secretPem}`,
                ],
              }),
            ],
          },
        ),
      ],
    });

    const summary = buildSanitizedCiSummary(resultsPath, null);
    expect(summary).toContain('| Test files | 0 / 1 passed (1 failed) |');
    expect(summary).not.toContain(secretBearer);
    expect(summary).not.toContain(secretProvider);
    expect(summary).not.toContain(secretPem);
    expect(summary).not.toContain('private-user');
    expect(summary).not.toContain('AssertionError');
  });

  it('S14: parses real Vitest 4 JSON reporter output and reports exact physical file count vs recursive suites', () => {
    const dir = createTempDir();
    const realReportPath = join(dir, 'real-vitest.json');
    const guiRoot = resolve(import.meta.dirname, '..');

    execFileSync(
      process.execPath,
      [
        resolve(guiRoot, 'node_modules/vitest/vitest.mjs'),
        'run',
        'dev/serverDiscovery.test.ts',
        'scripts/runNpmAudit.test.ts',
        '--reporter=json',
        `--outputFile.json=${realReportPath}`,
      ],
      { cwd: guiRoot, stdio: 'pipe', timeout: 30_000 },
    );

    const summary = buildSanitizedCiSummary(realReportPath, null);
    // Exactly 2 physical test files, whereas Vitest 4 reports >2 recursive describe() suites
    expect(summary).toContain('| Test files | 2 / 2 passed (0 failed) |');
    expect(summary).toMatch(/\| Test suites \| [3-9]\d* \/ [3-9]\d* passed \(0 failed\) \|/);
    expect(summary).toContain('`runNpmAudit.test.ts`');
    expect(summary).toContain('`serverDiscovery.test.ts`');
  }, 35_000);

  it('S15: lists all 6 security/isolation autotest suites across POSIX and Windows paths accurately', () => {
    const dir = createTempDir();
    const resultsPath = writeJson(dir, 'results.json', {
      numTotalTestSuites: 18,
      numPassedTestSuites: 18,
      numFailedTestSuites: 0,
      numTotalTests: 22,
      numPassedTests: 22,
      numFailedTests: 0,
      numPendingTests: 0,
      testResults: [
        makeFileResult('C:\\actions\\gui\\scripts\\auditBundle.test.ts', 'passed', ['passed', 'passed']),
        makeFileResult('C:\\actions\\gui\\dev\\eslintIsolation.test.ts', 'passed', ['passed', 'passed']),
        makeFileResult('/home/ci/gui/dev/previewIsolation.test.ts', 'passed', ['passed', 'passed']),
        makeFileResult('/home/ci/gui/dev/productionIsolation.test.ts', 'passed', ['passed', 'passed']),
        makeFileResult('C:\\actions\\gui\\scripts\\runNpmAudit.test.ts', 'passed', ['passed', 'passed']),
        makeFileResult('/home/ci/gui/dev/serverDiscovery.test.ts', 'passed', ['passed', 'passed']),
        makeFileResult('/home/ci/gui/src/regular.test.ts', 'passed', ['passed']),
      ],
    });

    const summary = buildSanitizedCiSummary(resultsPath, null);
    expect(summary).toContain('| Test files | 7 / 7 passed (0 failed) |');
    expect(summary).toContain('| `auditBundle.test.ts` | passed | 2 / 2 |');
    expect(summary).toContain('| `eslintIsolation.test.ts` | passed | 2 / 2 |');
    expect(summary).toContain('| `previewIsolation.test.ts` | passed | 2 / 2 |');
    expect(summary).toContain('| `productionIsolation.test.ts` | passed | 2 / 2 |');
    expect(summary).toContain('| `runNpmAudit.test.ts` | passed | 2 / 2 |');
    expect(summary).toContain('| `serverDiscovery.test.ts` | passed | 2 / 2 |');
    expect(summary).not.toContain('regular.test.ts');
  });

  it('returns structured counts and exits non-zero from CLI on missing or malformed Vitest JSON', () => {
    const dir = createTempDir();
    const validPath = writeJson(dir, 'valid.json', {
      numTotalTestSuites: 5,
      numPassedTestSuites: 5,
      numFailedTestSuites: 0,
      numTotalTests: 3,
      numPassedTests: 3,
      numFailedTests: 0,
      numPendingTests: 0,
      testResults: [
        makeFileResult('/repo/gui/src/one.test.ts', 'passed', ['passed', 'passed']),
        makeFileResult('/repo/gui/src/two.test.ts', 'passed', ['passed']),
      ],
    });
    const malformedPath = join(dir, 'malformed.json');
    writeFileSync(malformedPath, '{not json', 'utf8');

    const structured = generateSanitizedCiSummary(validPath, null);
    expect(structured.hasResultsErrors).toBe(false);
    expect(structured.files).toEqual({
      total: 2,
      passed: 2,
      failed: 0,
      skipped: 0,
      unreported: 0,
    });
    expect(structured.suites).toEqual({
      total: 5,
      passed: 5,
      failed: 0,
      skipped: 0,
    });

    const scriptPath = resolve(import.meta.dirname, 'writeCiSummary.mjs');
    const okRun = spawnSync(process.execPath, [scriptPath, validPath, join(dir, 'none.json')], {
      encoding: 'utf8',
    });
    expect(okRun.status).toBe(0);
    expect(okRun.stdout).toContain('| Test files | 2 / 2 passed (0 failed) |');

    const badRun = spawnSync(process.execPath, [scriptPath, malformedPath, join(dir, 'none.json')], {
      encoding: 'utf8',
    });
    expect(badRun.status).toBe(1);
    expect(badRun.stdout).toMatch(/malformed/i);
  });
});
