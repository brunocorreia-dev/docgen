import { spawnSync } from 'node:child_process';
import { appendFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const SEVERITIES = ['critical', 'high', 'moderate', 'low', 'info'];

/**
 * Parses and validates raw JSON output from `npm audit --json`.
 * Strictly distinguishes registry/network failures or malformed responses from
 * a completed audit (never treating an unavailable registry as 0 vulnerabilities).
 */
export function parseNpmAuditJson(rawStdout, exitStatus) {
  if (typeof rawStdout !== 'string' || rawStdout.trim().length === 0) {
    return {
      ok: false,
      reason: 'EMPTY_AUDIT_OUTPUT',
      message: `npm audit produced empty output (exit=${exitStatus ?? 'unknown'}).`,
    };
  }

  let parsed;
  try {
    parsed = JSON.parse(rawStdout);
  } catch {
    return {
      ok: false,
      reason: 'INVALID_AUDIT_JSON',
      message: `npm audit returned malformed JSON (exit=${exitStatus ?? 'unknown'}).`,
    };
  }

  if (!parsed || typeof parsed !== 'object') {
    return {
      ok: false,
      reason: 'INVALID_AUDIT_PAYLOAD',
      message: 'npm audit response is not a JSON object.',
    };
  }

  if (parsed.error) {
    const code =
      typeof parsed.error === 'object' && parsed.error && typeof parsed.error.code === 'string'
        ? parsed.error.code
        : 'REGISTRY_ERROR';
    return {
      ok: false,
      reason: 'AUDIT_SERVICE_UNAVAILABLE',
      message: `npm audit could not complete against the registry (${code}).`,
    };
  }

  const vulnCounts = parsed.metadata?.vulnerabilities;
  if (!vulnCounts || typeof vulnCounts !== 'object') {
    return {
      ok: false,
      reason: 'MISSING_AUDIT_METADATA',
      message: 'npm audit JSON is missing metadata.vulnerabilities.',
    };
  }

  const counts = {};
  for (const sev of SEVERITIES) {
    const val = vulnCounts[sev];
    if (typeof val !== 'number' || !Number.isFinite(val) || val < 0) {
      return {
        ok: false,
        reason: 'INVALID_SEVERITY_COUNT',
        message: `npm audit JSON has invalid count for severity "${sev}".`,
      };
    }
    counts[sev] = val;
  }

  const total =
    typeof vulnCounts.total === 'number' && Number.isFinite(vulnCounts.total)
      ? vulnCounts.total
      : SEVERITIES.reduce((sum, sev) => sum + counts[sev], 0);

  const depMeta = parsed.metadata?.dependencies ?? {};

  return {
    ok: true,
    counts: { ...counts, total },
    dependencies: {
      prod: Number(depMeta.prod ?? 0),
      dev: Number(depMeta.dev ?? 0),
      total: Number(depMeta.total ?? 0),
    },
    blocking: counts.critical + counts.high,
  };
}

export function formatNpmAuditMarkdown(allResult, prodResult) {
  const lines = [
    '## Frontend npm Dependency Audit (counts only)',
    '',
    '| Scope | Critical | High | Moderate | Low | Info | Total | Policy (`>= high`) |',
    '|---|---:|---:|---:|---:|---:|---:|---|',
  ];

  for (const [label, res] of [
    ['Production (`--omit=dev`)', prodResult],
    ['All (`prod + dev`)', allResult],
  ]) {
    if (!res.ok) {
      lines.push(`| ${label} | — | — | — | — | — | — | ERROR (${res.reason}) |`);
    } else {
      const c = res.counts;
      const status = res.blocking === 0 ? 'PASS' : `FAIL (${res.blocking} blocking)`;
      lines.push(
        `| ${label} | ${c.critical} | ${c.high} | ${c.moderate} | ${c.low} | ${c.info} | ${c.total} | ${status} |`,
      );
    }
  }

  lines.push('');
  return `${lines.join('\n')}\n`;
}

function invokeNpmAudit(extraArgs) {
  const npmCmd = process.platform === 'win32' ? 'npm.cmd' : 'npm';
  const result = spawnSync(npmCmd, ['audit', '--json', ...extraArgs], {
    encoding: 'utf8',
    maxBuffer: 10 * 1024 * 1024,
  });

  if (result.error) {
    return {
      ok: false,
      reason: 'AUDIT_EXECUTION_FAILED',
      message: `Failed to execute npm audit (${result.error.message}).`,
    };
  }

  return parseNpmAuditJson(result.stdout ?? '', result.status);
}

const invokedAsCli =
  process.argv[1] && resolve(process.argv[1]) === resolve(fileURLToPath(import.meta.url));

if (invokedAsCli) {
  const prodResult = invokeNpmAudit(['--omit=dev']);
  const allResult = invokeNpmAudit([]);
  const markdown = formatNpmAuditMarkdown(allResult, prodResult);

  if (process.env.GITHUB_STEP_SUMMARY) {
    appendFileSync(process.env.GITHUB_STEP_SUMMARY, markdown, 'utf8');
  }
  process.stdout.write(markdown);

  if (!prodResult.ok) {
    console.error(`NPM_AUDIT_ERROR (production): ${prodResult.message}`);
    process.exit(2);
  }
  if (!allResult.ok) {
    console.error(`NPM_AUDIT_ERROR (all): ${allResult.message}`);
    process.exit(2);
  }

  if (prodResult.blocking > 0 || allResult.blocking > 0) {
    console.error(
      `NPM_AUDIT_BLOCKED: prod_blocking=${prodResult.blocking}, all_blocking=${allResult.blocking} (policy blocks high and critical).`,
    );
    process.exit(1);
  }

  console.log(
    `NPM_AUDIT_PASS: prod_total=${prodResult.counts.total}, all_total=${allResult.counts.total} (0 high, 0 critical).`,
  );
  process.exit(0);
}
