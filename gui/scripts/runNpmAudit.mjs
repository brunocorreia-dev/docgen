import { spawnSync } from 'node:child_process';
import { appendFileSync, statSync } from 'node:fs';
import { posix as posixPath, resolve, win32 as win32Path } from 'node:path';
import { fileURLToPath } from 'node:url';

const SEVERITIES = ['critical', 'high', 'moderate', 'low', 'info'];
const DEFAULT_AUDIT_TIMEOUT_MS = 60_000;
const NPM_CLI_BASENAME_PATTERN = /^npm-cli\.[cm]?js$/i;
const SAFE_CODE_PATTERN = /^[A-Za-z0-9_-]{1,40}$/;

function isExistingRegularFile(filePath) {
  try {
    return statSync(filePath).isFile();
  } catch {
    return false;
  }
}

function sanitizeSymbolicCode(rawCode, fallback) {
  if (typeof rawCode === 'string' && SAFE_CODE_PATTERN.test(rawCode)) {
    return rawCode;
  }
  return fallback;
}

/**
 * Resolves a shell-free Node.js + `npm-cli.js` launch specification across Windows,
 * Linux, and macOS without invoking `.cmd` wrappers (avoiding Node's `EINVAL` on
 * Windows `spawnSync('npm.cmd', ...)` without `shell: true`).
 */
export function resolveNpmLaunchSpec(extraArgs = [], options = {}) {
  const platform = options.platform ?? process.platform;
  const execPath = options.execPath ?? process.execPath;
  const env = options.env ?? process.env;
  const isFileSync = typeof options.isFileSync === 'function' ? options.isFileSync : isExistingRegularFile;
  const pathImpl = platform === 'win32' ? win32Path : posixPath;

  if (typeof execPath !== 'string' || execPath.trim().length === 0) {
    return {
      ok: false,
      reason: 'INVALID_NODE_EXECPATH',
      message: 'Active Node.js executable path is unavailable.',
    };
  }

  const configuredExecPath = typeof env.npm_execpath === 'string' ? env.npm_execpath.trim() : '';
  if (configuredExecPath.length > 0) {
    const base = pathImpl.basename(configuredExecPath);
    if (!NPM_CLI_BASENAME_PATTERN.test(base) || !isFileSync(configuredExecPath)) {
      return {
        ok: false,
        reason: 'INVALID_NPM_ENTRYPOINT',
        message: 'Configured npm_execpath does not point to a valid npm-cli JavaScript entrypoint.',
      };
    }
    return {
      ok: true,
      command: execPath,
      args: [configuredExecPath, 'audit', '--json', ...extraArgs],
    };
  }

  // Fallback for direct `node scripts/runNpmAudit.mjs` invocation (outside `npm run`).
  const execDir = pathImpl.dirname(execPath);
  const candidates =
    platform === 'win32'
      ? [
          pathImpl.join(execDir, 'node_modules', 'npm', 'bin', 'npm-cli.js'),
          pathImpl.join(execDir, '..', 'node_modules', 'npm', 'bin', 'npm-cli.js'),
        ]
      : [
          pathImpl.join(execDir, '..', 'lib', 'node_modules', 'npm', 'bin', 'npm-cli.js'),
          pathImpl.join(execDir, '..', 'node_modules', 'npm', 'bin', 'npm-cli.js'),
          pathImpl.join(execDir, '..', 'share', 'npm', 'bin', 'npm-cli.js'),
          pathImpl.join(execDir, 'node_modules', 'npm', 'bin', 'npm-cli.js'),
        ];

  for (const candidate of candidates) {
    if (isFileSync(candidate)) {
      return {
        ok: true,
        command: execPath,
        args: [candidate, 'audit', '--json', ...extraArgs],
      };
    }
  }

  return {
    ok: false,
    reason: 'NPM_ENTRYPOINT_NOT_FOUND',
    message: 'Could not locate npm-cli.js relative to the active Node.js runtime.',
  };
}

/**
 * Parses and validates raw JSON output from `npm audit --json`.
 * Strictly distinguishes registry/network failures, abnormal exits, or malformed
 * responses from a completed audit (never treating an unavailable registry or crashed
 * execution as 0 vulnerabilities).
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

  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return {
      ok: false,
      reason: 'INVALID_AUDIT_PAYLOAD',
      message: 'npm audit response is not a JSON object.',
    };
  }

  if (parsed.error) {
    const rawCode =
      typeof parsed.error === 'object' && parsed.error && typeof parsed.error.code === 'string'
        ? parsed.error.code
        : '';
    const code = sanitizeSymbolicCode(rawCode, 'REGISTRY_ERROR');
    return {
      ok: false,
      reason: 'AUDIT_SERVICE_UNAVAILABLE',
      message: `npm audit could not complete against the registry (${code}).`,
    };
  }

  const vulnCounts = parsed.metadata?.vulnerabilities;
  if (!vulnCounts || typeof vulnCounts !== 'object' || Array.isArray(vulnCounts)) {
    return {
      ok: false,
      reason: 'MISSING_AUDIT_METADATA',
      message: 'npm audit JSON is missing metadata.vulnerabilities.',
    };
  }

  const counts = {};
  for (const sev of SEVERITIES) {
    const val = vulnCounts[sev];
    if (typeof val !== 'number' || !Number.isFinite(val) || !Number.isInteger(val) || val < 0) {
      return {
        ok: false,
        reason: 'INVALID_SEVERITY_COUNT',
        message: `npm audit JSON has invalid count for severity "${sev}".`,
      };
    }
    counts[sev] = val;
  }

  const sumSeverities = SEVERITIES.reduce((sum, sev) => sum + counts[sev], 0);
  if (vulnCounts.total !== undefined) {
    if (
      typeof vulnCounts.total !== 'number' ||
      !Number.isFinite(vulnCounts.total) ||
      !Number.isInteger(vulnCounts.total) ||
      vulnCounts.total < 0
    ) {
      return {
        ok: false,
        reason: 'INVALID_SEVERITY_COUNT',
        message: 'npm audit JSON has invalid total vulnerability count.',
      };
    }
  }
  const total = typeof vulnCounts.total === 'number' ? vulnCounts.total : sumSeverities;

  if (exitStatus !== 0 && exitStatus !== 1) {
    return {
      ok: false,
      reason: 'AUDIT_ABNORMAL_EXIT',
      message: `npm audit exited abnormally (exit=${exitStatus ?? 'unknown'}).`,
    };
  }

  if (exitStatus === 1 && total === 0) {
    return {
      ok: false,
      reason: 'AUDIT_EXIT_STATUS_MISMATCH',
      message: 'npm audit exited with code 1 despite reporting zero vulnerabilities.',
    };
  }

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

export function evaluateNpmAuditPolicy(allResult, prodResult) {
  if (!prodResult.ok) {
    return {
      exitCode: 2,
      status: 'ERROR',
      message: `NPM_AUDIT_ERROR (production): ${prodResult.message}`,
    };
  }
  if (!allResult.ok) {
    return {
      exitCode: 2,
      status: 'ERROR',
      message: `NPM_AUDIT_ERROR (all): ${allResult.message}`,
    };
  }
  if (prodResult.blocking > 0 || allResult.blocking > 0) {
    return {
      exitCode: 1,
      status: 'BLOCKED',
      message: `NPM_AUDIT_BLOCKED: prod_blocking=${prodResult.blocking}, all_blocking=${allResult.blocking} (policy blocks high and critical).`,
    };
  }
  return {
    exitCode: 0,
    status: 'PASS',
    message: `NPM_AUDIT_PASS: prod_total=${prodResult.counts.total}, all_total=${allResult.counts.total} (0 high, 0 critical).`,
  };
}

export function invokeNpmAudit(extraArgs = [], options = {}) {
  const spec =
    typeof options.resolveSpec === 'function'
      ? options.resolveSpec(extraArgs)
      : resolveNpmLaunchSpec(extraArgs, options);

  if (!spec.ok) {
    return spec;
  }

  const spawnFn = typeof options.spawnSyncImpl === 'function' ? options.spawnSyncImpl : spawnSync;
  const timeoutMs =
    typeof options.timeoutMs === 'number' && Number.isFinite(options.timeoutMs) && options.timeoutMs > 0
      ? options.timeoutMs
      : DEFAULT_AUDIT_TIMEOUT_MS;

  const result = spawnFn(spec.command, spec.args, {
    encoding: 'utf8',
    shell: false,
    maxBuffer: 10 * 1024 * 1024,
    timeout: timeoutMs,
    env: options.env ?? process.env,
  });

  if (result.error) {
    const rawCode =
      typeof result.error === 'object' && result.error && 'code' in result.error
        ? result.error.code
        : '';
    if (rawCode === 'ETIMEDOUT') {
      return {
        ok: false,
        reason: 'AUDIT_TIMEOUT',
        message: 'npm audit timed out before completing.',
      };
    }
    const safeCode = sanitizeSymbolicCode(rawCode, 'SPAWN_ERROR');
    return {
      ok: false,
      reason: 'AUDIT_EXECUTION_FAILED',
      message: `Failed to execute npm audit (${safeCode}).`,
    };
  }

  if (result.signal) {
    const safeSignal = sanitizeSymbolicCode(result.signal, 'UNKNOWN_SIGNAL');
    return {
      ok: false,
      reason: 'AUDIT_PROCESS_INTERRUPTED',
      message: `npm audit was interrupted by signal (${safeSignal}).`,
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

  const decision = evaluateNpmAuditPolicy(allResult, prodResult);
  if (decision.exitCode === 0) {
    console.log(decision.message);
  } else {
    console.error(decision.message);
  }
  process.exit(decision.exitCode);
}
