import { appendFileSync, existsSync, readFileSync } from 'node:fs';
import { basename, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const AUDIT_TEST_FILES = new Set([
  'auditBundle.test.ts',
  'productionIsolation.test.ts',
  'eslintIsolation.test.ts',
  'serverDiscovery.test.ts',
]);

/**
 * Generates a sanitized, counts-only Markdown summary for `$GITHUB_STEP_SUMMARY`.
 *
 * SECURITY INVARIANT (P2-04 / AC-17):
 * Emits ONLY aggregate test counts, audit-suite file pass status, and numeric V8
 * coverage percentages — NEVER failure messages, stack traces, or raw test stdout.
 */
export function buildSanitizedCiSummary(resultsJsonPath, coverageSummaryPath) {
  const lines = ['## Frontend Verification Summary', ''];

  if (resultsJsonPath && existsSync(resultsJsonPath)) {
    const raw = JSON.parse(readFileSync(resultsJsonPath, 'utf8'));
    const totalFiles = Number(raw.numTotalTestSuites ?? 0);
    const passedFiles = Number(raw.numPassedTestSuites ?? 0);
    const failedFiles = Number(raw.numFailedTestSuites ?? 0);
    const totalTests = Number(raw.numTotalTests ?? 0);
    const passedTests = Number(raw.numPassedTests ?? 0);
    const failedTests = Number(raw.numFailedTests ?? 0);
    const skippedTests = Number(raw.numPendingTests ?? 0);

    lines.push('| Metric | Value |');
    lines.push('|---|---|');
    lines.push(`| Test files | ${passedFiles} / ${totalFiles} passed (${failedFiles} failed) |`);
    lines.push(
      `| Tests | ${passedTests} / ${totalTests} passed (${failedTests} failed, ${skippedTests} skipped) |`,
    );
    lines.push('');

    const testResults = Array.isArray(raw.testResults) ? raw.testResults : [];
    const auditSuites = testResults
      .map((suite) => {
        const name = basename(String(suite.name ?? ''));
        const assertions = Array.isArray(suite.assertionResults) ? suite.assertionResults : [];
        const passed = assertions.filter((a) => a.status === 'passed').length;
        return {
          name,
          status: String(suite.status ?? 'unknown'),
          passed,
          total: assertions.length,
        };
      })
      .filter((suite) => AUDIT_TEST_FILES.has(suite.name))
      .sort((a, b) => a.name.localeCompare(b.name));

    if (auditSuites.length > 0) {
      lines.push('### Security & Isolation Autotests');
      lines.push('');
      lines.push('| Suite | Status | Tests |');
      lines.push('|---|---|---|');
      for (const suite of auditSuites) {
        lines.push(`| \`${suite.name}\` | ${suite.status} | ${suite.passed} / ${suite.total} |`);
      }
      lines.push('');
    }
  }

  if (coverageSummaryPath && existsSync(coverageSummaryPath)) {
    const cov = JSON.parse(readFileSync(coverageSummaryPath, 'utf8'));
    const total = cov.total ?? {};
    lines.push('### V8 Code Coverage');
    lines.push('');
    lines.push('| Metric | Covered | Total | Coverage |');
    lines.push('|---|---|---|---|');
    for (const key of ['lines', 'statements', 'functions', 'branches']) {
      const m = total[key];
      if (m && typeof m.pct === 'number') {
        lines.push(`| ${key} | ${m.covered} | ${m.total} | ${m.pct.toFixed(2)}% |`);
      }
    }
    lines.push('');
  }

  return `${lines.join('\n')}\n`;
}

const invokedAsCli =
  process.argv[1] && resolve(process.argv[1]) === resolve(fileURLToPath(import.meta.url));

if (invokedAsCli) {
  const resultsPath = process.argv[2] ? resolve(process.argv[2]) : resolve('reports/vitest-results.json');
  const coveragePath = process.argv[3]
    ? resolve(process.argv[3])
    : resolve('coverage/coverage-summary.json');
  const markdown = buildSanitizedCiSummary(resultsPath, coveragePath);

  if (process.env.GITHUB_STEP_SUMMARY) {
    appendFileSync(process.env.GITHUB_STEP_SUMMARY, markdown, 'utf8');
  } else {
    process.stdout.write(markdown);
  }
}
