import { appendFileSync, existsSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const AUDIT_TEST_FILES = new Set([
  'auditBundle.test.ts',
  'eslintIsolation.test.ts',
  'previewIsolation.test.ts',
  'productionIsolation.test.ts',
  'runNpmAudit.test.ts',
  'serverDiscovery.test.ts',
]);

const SKIPPED_STATUSES = new Set(['skipped', 'pending', 'todo']);

function isPlainObject(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

function toNonNegativeInt(value) {
  if (typeof value !== 'number' || !Number.isFinite(value) || !Number.isInteger(value) || value < 0) {
    return null;
  }
  return value;
}

function extractCrossPlatformBasename(filePath) {
  if (typeof filePath !== 'string') {
    return '';
  }
  const normalized = filePath.replaceAll('\\', '/').replace(/\/+$/, '');
  const idx = normalized.lastIndexOf('/');
  return idx >= 0 ? normalized.slice(idx + 1) : normalized;
}

/**
 * Classifies one physical test file entry from Vitest's `testResults` array.
 *
 * A file with zero assertions or an unknown status is NEVER counted as `passed`.
 *
 * @returns {'passed' | 'failed' | 'skipped' | 'unreported'}
 */
function classifyTestFileResult(entry) {
  if (!isPlainObject(entry)) {
    return 'unreported';
  }

  const status = typeof entry.status === 'string' ? entry.status.trim().toLowerCase() : '';
  const assertions = Array.isArray(entry.assertionResults) ? entry.assertionResults : null;

  if (
    status === 'failed' ||
    (assertions !== null &&
      assertions.some(
        (assertion) =>
          isPlainObject(assertion) &&
          typeof assertion.status === 'string' &&
          assertion.status.trim().toLowerCase() === 'failed',
      ))
  ) {
    return 'failed';
  }

  if (SKIPPED_STATUSES.has(status)) {
    return 'skipped';
  }

  if (status === 'passed') {
    if (assertions === null || assertions.length === 0) {
      return 'unreported';
    }

    let passedAssertions = 0;
    let skippedAssertions = 0;
    let unrecognizedAssertions = 0;

    for (const assertion of assertions) {
      const aStatus =
        isPlainObject(assertion) && typeof assertion.status === 'string'
          ? assertion.status.trim().toLowerCase()
          : '';
      if (aStatus === 'passed') {
        passedAssertions += 1;
      } else if (SKIPPED_STATUSES.has(aStatus)) {
        skippedAssertions += 1;
      } else {
        unrecognizedAssertions += 1;
      }
    }

    if (unrecognizedAssertions > 0) {
      return 'unreported';
    }
    if (passedAssertions === 0 && skippedAssertions === assertions.length) {
      return 'skipped';
    }
    if (passedAssertions > 0) {
      return 'passed';
    }
    return 'unreported';
  }

  return 'unreported';
}

function formatBreakdown(passed, total, failed, skipped, unreported = 0) {
  const details = [`${failed} failed`];
  if (skipped > 0) {
    details.push(`${skipped} skipped`);
  }
  if (unreported > 0) {
    details.push(`${unreported} unreported`);
  }
  return `${passed} / ${total} passed (${details.join(', ')})`;
}

function computeFileCounts(testResults) {
  const counts = {
    total: testResults.length,
    passed: 0,
    failed: 0,
    skipped: 0,
    unreported: 0,
  };

  for (const entry of testResults) {
    const classification = classifyTestFileResult(entry);
    counts[classification] += 1;
  }

  return counts;
}

function computeSuiteCounts(raw) {
  const total = toNonNegativeInt(raw.numTotalTestSuites);
  const passed = toNonNegativeInt(raw.numPassedTestSuites);
  const failed = toNonNegativeInt(raw.numFailedTestSuites);
  const skipped = toNonNegativeInt(raw.numPendingTestSuites) ?? 0;

  if (total === null || passed === null || failed === null) {
    return null;
  }
  return { total, passed, failed, skipped };
}

function computeTestCounts(raw, testResults) {
  const total = toNonNegativeInt(raw.numTotalTests);
  const passed = toNonNegativeInt(raw.numPassedTests);
  const failed = toNonNegativeInt(raw.numFailedTests);
  const pending = toNonNegativeInt(raw.numPendingTests);
  const todo = toNonNegativeInt(raw.numTodoTests);

  if (total !== null && passed !== null && failed !== null) {
    const skipped = (pending ?? 0) + (todo ?? 0);
    return { total, passed, failed, skipped };
  }

  // Fallback derived directly from assertionResults when top-level counters are absent.
  let derivedTotal = 0;
  let derivedPassed = 0;
  let derivedFailed = 0;
  let derivedSkipped = 0;

  for (const entry of testResults) {
    if (!isPlainObject(entry) || !Array.isArray(entry.assertionResults)) {
      continue;
    }
    for (const assertion of entry.assertionResults) {
      derivedTotal += 1;
      const aStatus =
        isPlainObject(assertion) && typeof assertion.status === 'string'
          ? assertion.status.trim().toLowerCase()
          : '';
      if (aStatus === 'passed') {
        derivedPassed += 1;
      } else if (aStatus === 'failed') {
        derivedFailed += 1;
      } else if (SKIPPED_STATUSES.has(aStatus)) {
        derivedSkipped += 1;
      }
    }
  }

  return {
    total: derivedTotal,
    passed: derivedPassed,
    failed: derivedFailed,
    skipped: derivedSkipped,
  };
}

/**
 * Generates a structured, counts-only CI summary from Vitest JSON and V8 coverage reports.
 *
 * SECURITY INVARIANT (P2-04 / AC-17 / P2-03):
 * - Computes physical test file counts directly from `raw.testResults` rather than
 *   Vitest's recursive `numTotalTestSuites` counter (which counts nested `describe()` blocks).
 * - Emits ONLY aggregate numeric counts, allowlisted security/isolation suite basenames,
 *   and numeric V8 coverage percentages — NEVER failure messages, stack traces, test titles,
 *   arbitrary file paths, or raw report excerpts.
 */
export function generateSanitizedCiSummary(resultsJsonPath, coverageSummaryPath) {
  const lines = ['## Frontend Verification Summary', ''];
  const warnings = [];
  let hasResultsErrors = false;
  let files = null;
  let suites = null;
  let tests = null;
  let coverageAvailable = false;

  if (!resultsJsonPath || !existsSync(resultsJsonPath)) {
    hasResultsErrors = true;
    const warning = 'Vitest JSON report unavailable (file not found). No test pass counts were reported.';
    warnings.push(warning);
    lines.push(`> **Warning:** ${warning}`, '');
  } else {
    let raw = null;
    try {
      raw = JSON.parse(readFileSync(resultsJsonPath, 'utf8'));
    } catch {
      hasResultsErrors = true;
      const warning =
        'Vitest JSON report is malformed and could not be parsed. No test pass counts were reported.';
      warnings.push(warning);
      lines.push(`> **Warning:** ${warning}`, '');
    }

    if (!hasResultsErrors) {
      if (!isPlainObject(raw) || !Array.isArray(raw.testResults)) {
        hasResultsErrors = true;
        const warning =
          'Vitest JSON report is invalid or incomplete (missing testResults array). No test pass counts were reported.';
        warnings.push(warning);
        lines.push(`> **Warning:** ${warning}`, '');
      } else {
        files = computeFileCounts(raw.testResults);
        suites = computeSuiteCounts(raw);
        tests = computeTestCounts(raw, raw.testResults);

        lines.push('| Metric | Value |');
        lines.push('|---|---|');
        lines.push(
          `| Test files | ${formatBreakdown(
            files.passed,
            files.total,
            files.failed,
            files.skipped,
            files.unreported,
          )} |`,
        );
        if (suites !== null) {
          lines.push(
            `| Test suites | ${formatBreakdown(
              suites.passed,
              suites.total,
              suites.failed,
              suites.skipped,
            )} |`,
          );
        }
        lines.push(
          `| Tests | ${tests.passed} / ${tests.total} passed (${tests.failed} failed, ${tests.skipped} skipped) |`,
        );
        lines.push('');

        const auditSuites = raw.testResults
          .map((suite) => {
            const name = extractCrossPlatformBasename(isPlainObject(suite) ? suite.name : '');
            const assertions =
              isPlainObject(suite) && Array.isArray(suite.assertionResults)
                ? suite.assertionResults
                : [];
            const passedAssertions = assertions.filter(
              (a) =>
                isPlainObject(a) &&
                typeof a.status === 'string' &&
                a.status.trim().toLowerCase() === 'passed',
            ).length;
            return {
              name,
              status: classifyTestFileResult(suite),
              passed: passedAssertions,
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
    }
  }

  if (coverageSummaryPath && existsSync(coverageSummaryPath)) {
    let cov = null;
    let coverageParseFailed = false;
    try {
      cov = JSON.parse(readFileSync(coverageSummaryPath, 'utf8'));
    } catch {
      coverageParseFailed = true;
    }

    if (coverageParseFailed || !isPlainObject(cov) || !isPlainObject(cov.total)) {
      const warning = 'V8 code coverage summary is malformed and could not be parsed.';
      warnings.push(warning);
      lines.push('### V8 Code Coverage', '', `> **Warning:** ${warning}`, '');
    } else {
      const total = cov.total;
      const rows = [];
      for (const key of ['lines', 'statements', 'functions', 'branches']) {
        const m = total[key];
        if (
          isPlainObject(m) &&
          typeof m.covered === 'number' &&
          Number.isFinite(m.covered) &&
          typeof m.total === 'number' &&
          Number.isFinite(m.total) &&
          typeof m.pct === 'number' &&
          Number.isFinite(m.pct)
        ) {
          rows.push(`| ${key} | ${m.covered} | ${m.total} | ${m.pct.toFixed(2)}% |`);
        }
      }

      if (rows.length > 0) {
        coverageAvailable = true;
        lines.push('### V8 Code Coverage');
        lines.push('');
        lines.push('| Metric | Covered | Total | Coverage |');
        lines.push('|---|---|---|---|');
        lines.push(...rows);
        lines.push('');
      } else {
        lines.push('### V8 Code Coverage', '', '_V8 code coverage summary unavailable._', '');
      }
    }
  } else {
    lines.push('### V8 Code Coverage', '', '_V8 code coverage summary unavailable._', '');
  }

  return {
    markdown: `${lines.join('\n')}\n`,
    hasResultsErrors,
    files,
    suites,
    tests,
    coverageAvailable,
    warnings,
  };
}

export function buildSanitizedCiSummary(resultsJsonPath, coverageSummaryPath) {
  return generateSanitizedCiSummary(resultsJsonPath, coverageSummaryPath).markdown;
}

const invokedAsCli =
  process.argv[1] && resolve(process.argv[1]) === resolve(fileURLToPath(import.meta.url));

if (invokedAsCli) {
  const resultsPath = process.argv[2] ? resolve(process.argv[2]) : resolve('reports/vitest-results.json');
  const coveragePath = process.argv[3]
    ? resolve(process.argv[3])
    : resolve('coverage/coverage-summary.json');
  const summary = generateSanitizedCiSummary(resultsPath, coveragePath);

  if (process.env.GITHUB_STEP_SUMMARY) {
    appendFileSync(process.env.GITHUB_STEP_SUMMARY, summary.markdown, 'utf8');
  }
  process.stdout.write(summary.markdown);

  if (summary.hasResultsErrors) {
    process.exitCode = 1;
  }
}
