import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { extname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const TEXT_EXTENSIONS = new Set([
  '.html',
  '.htm',
  '.js',
  '.mjs',
  '.cjs',
  '.css',
  '.json',
  '.svg',
  '.txt',
  '.xml',
  '.webmanifest',
  '.map',
]);

const FORBIDDEN_FILENAME_RULES = [
  {
    ruleId: 'FORBIDDEN_SOURCEMAP_FILE',
    category: 'sourcemap',
    test: (relPosix) => relPosix.endsWith('.map'),
  },
  {
    ruleId: 'FORBIDDEN_ENV_FILE',
    category: 'dev-only',
    test: (relPosix) => /(^|\/)\.env(\.|$)/i.test(relPosix),
  },
  {
    ruleId: 'FORBIDDEN_SERVER_DISCOVERY_FILE',
    category: 'dev-only',
    test: (relPosix) => /(^|\/)server\.json$/i.test(relPosix),
  },
  {
    ruleId: 'FORBIDDEN_TEST_FILE',
    category: 'dev-only',
    test: (relPosix) => /\.(test|spec)\.[cm]?[jt]sx?$/i.test(relPosix),
  },
];

const CONTENT_RULES = [
  {
    ruleId: 'SOURCEMAP_DIRECTIVE',
    category: 'sourcemap',
    pattern: /[#@]\s*sourceMappingURL\s*=/g,
  },
  {
    ruleId: 'DEV_VITE_CLIENT_REF',
    category: 'dev-only',
    pattern: /\/@vite\/client|\/src\/main\.tsx/g,
  },
  {
    ruleId: 'DEV_SERVER_DISCOVERY_REF',
    category: 'dev-only',
    pattern:
      /runtime(?:\/|\\{1,2})server\.json|serverDiscovery|DOCGEN_DATA_DIR|DOCGEN_SERVER_DISCOVERY_FILE|DOCGEN_DEV_PROXY_AUTH|DOCGEN_BACKEND_URL/g,
  },
  {
    ruleId: 'DEMO_MODE_ENV_VAR',
    category: 'demo-data',
    pattern: /VITE_DOCGEN_DATA_MODE/g,
  },
  {
    ruleId: 'DEMO_FIXTURE_IDENTIFIER',
    category: 'demo-data',
    pattern:
      /DEMO_OVERVIEW_SNAPSHOT|DemoDocGenClient|DemoModeBanner|demoFixtures|demoClientBridge/g,
  },
  {
    ruleId: 'DEMO_MODE_UI_LABEL',
    category: 'demo-data',
    pattern: /DEMO MODE|FIXTURE DATA|demo fixtures/g,
  },
  {
    ruleId: 'DEMO_FIXTURE_PAYLOAD',
    category: 'demo-data',
    pattern: /\b(?:proj-docgen-core|proj-billing-api|TSK-040|TSK-039|EXE-108|DOC-001)\b/g,
  },
  {
    ruleId: 'HARDCODED_BEARER_TOKEN',
    category: 'credential',
    pattern: /Authorization['"]?\s*[:=]\s*['"]?Bearer\s+[A-Za-z0-9._~+/-]{16,}/gi,
  },
  {
    ruleId: 'PRIVATE_KEY_MATERIAL',
    category: 'credential',
    pattern: /-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----/g,
  },
  {
    ruleId: 'HARDCODED_PROVIDER_TOKEN',
    category: 'credential',
    pattern: /\b(?:ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-[A-Za-z0-9]{20,})\b/g,
  },
];

function toPosix(filePath) {
  return filePath.replace(/\\/g, '/');
}

function collectFilesRecursively(rootDir, currentDir = rootDir, acc = []) {
  for (const entry of readdirSync(currentDir, { withFileTypes: true })) {
    const fullPath = join(currentDir, entry.name);
    if (entry.isDirectory()) {
      collectFilesRecursively(rootDir, fullPath, acc);
    } else if (entry.isFile()) {
      acc.push(fullPath);
    }
  }
  return acc;
}

function countRegexMatches(content, regex) {
  regex.lastIndex = 0;
  let count = 0;
  while (regex.exec(content) !== null) {
    count += 1;
    if (regex.lastIndex === 0) break;
  }
  return count;
}

function countLiteralOccurrences(content, literal) {
  if (!literal) return 0;
  let count = 0;
  let idx = content.indexOf(literal);
  while (idx !== -1) {
    count += 1;
    idx = content.indexOf(literal, idx + literal.length);
  }
  return count;
}

/**
 * Audits all emitted artifacts under `distDir` (HTML, JS chunks, CSS, SVG, JSON,
 * and files copied from `public/`).
 *
 * SECURITY INVARIANT:
 * Findings NEVER include raw matched text, snippets, or secret values — only the
 * relative file path, rule identifier, category, and match count.
 */
export function auditProductionBundle(distDir, options = {}) {
  const resolvedDir = resolve(distDir);
  const violations = [];

  if (!existsSync(resolvedDir) || !statSync(resolvedDir).isDirectory()) {
    return {
      ok: false,
      distDir: toPosix(resolvedDir),
      filesScanned: 0,
      jsChunks: 0,
      violations: [
        {
          file: '.',
          ruleId: 'MISSING_DIST_DIR',
          category: 'structure',
          count: 1,
        },
      ],
    };
  }

  const absoluteFiles = collectFilesRecursively(resolvedDir).sort();
  const relativeFiles = absoluteFiles.map((filePath) => toPosix(relative(resolvedDir, filePath)));

  if (!relativeFiles.includes('index.html')) {
    violations.push({
      file: 'index.html',
      ruleId: 'MISSING_INDEX_HTML',
      category: 'structure',
      count: 1,
    });
  }

  const jsChunks = relativeFiles.filter(
    (relPath) => relPath.startsWith('assets/') && /\.[cm]?js$/.test(relPath),
  );
  if (jsChunks.length === 0) {
    violations.push({
      file: 'assets/',
      ruleId: 'MISSING_JS_CHUNKS',
      category: 'structure',
      count: 1,
    });
  }

  const forbiddenLiterals = Array.isArray(options.forbiddenLiterals)
    ? options.forbiddenLiterals.filter((value) => typeof value === 'string' && value.length > 0)
    : [];

  for (let i = 0; i < absoluteFiles.length; i += 1) {
    const absPath = absoluteFiles[i];
    const relPath = relativeFiles[i];

    for (const fileRule of FORBIDDEN_FILENAME_RULES) {
      if (fileRule.test(relPath)) {
        violations.push({
          file: relPath,
          ruleId: fileRule.ruleId,
          category: fileRule.category,
          count: 1,
        });
      }
    }

    const ext = extname(relPath).toLowerCase();
    const shouldInspectText = TEXT_EXTENSIONS.has(ext) || relPath.endsWith('.env');
    if (!shouldInspectText) {
      continue;
    }

    const content = readFileSync(absPath, 'utf8');

    for (const rule of CONTENT_RULES) {
      const count = countRegexMatches(content, rule.pattern);
      if (count > 0) {
        violations.push({
          file: relPath,
          ruleId: rule.ruleId,
          category: rule.category,
          count,
        });
      }
    }

    for (let literalIndex = 0; literalIndex < forbiddenLiterals.length; literalIndex += 1) {
      const count = countLiteralOccurrences(content, forbiddenLiterals[literalIndex]);
      if (count > 0) {
        violations.push({
          file: relPath,
          ruleId: `FORBIDDEN_CANARY_${literalIndex + 1}`,
          category: 'isolation',
          count,
        });
      }
    }
  }

  return {
    ok: violations.length === 0,
    distDir: toPosix(resolvedDir),
    filesScanned: relativeFiles.length,
    jsChunks: jsChunks.length,
    violations,
  };
}

function parseCliArgs(argv) {
  let dir = resolve(fileURLToPath(new URL('../dist', import.meta.url)));
  for (let i = 0; i < argv.length; i += 1) {
    if (argv[i] === '--dir' && argv[i + 1]) {
      dir = resolve(argv[i + 1]);
      i += 1;
    }
  }
  return { dir };
}

const invokedAsCli =
  process.argv[1] && resolve(process.argv[1]) === resolve(fileURLToPath(import.meta.url));

if (invokedAsCli) {
  const { dir } = parseCliArgs(process.argv.slice(2));
  const report = auditProductionBundle(dir);

  if (report.ok) {
    console.log(
      `BUNDLE_AUDIT_PASS: scanned ${report.filesScanned} file(s) (${report.jsChunks} JS chunk(s)) — 0 violations.`,
    );
    process.exit(0);
  }

  console.error(
    `BUNDLE_AUDIT_FAIL: found ${report.violations.length} violation(s) across ${report.filesScanned} scanned file(s):`,
  );
  for (const finding of report.violations) {
    console.error(`  - [${finding.category}:${finding.ruleId}] ${finding.file} (matches=${finding.count})`);
  }
  process.exit(1);
}
