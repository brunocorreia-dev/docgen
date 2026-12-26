import { existsSync, lstatSync, readdirSync, readFileSync } from 'node:fs';
import { extname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const MAX_AUDITED_FILE_BYTES = 20 * 1024 * 1024; // 20 MiB upper bound per emitted asset
const UTF8_STRICT_DECODER = new TextDecoder('utf-8', { fatal: true });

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
  {
    ruleId: 'FORBIDDEN_PRIVATE_MATERIAL_FILE',
    category: 'credential',
    test: (relPosix) =>
      /\.(?:key|p12|pfx|jks|keystore)$/i.test(relPosix) ||
      /(^|\/)(?:id_rsa|id_ed25519|id_ecdsa|\.npmrc|\.netrc|\.pypirc|credentials\.json|secrets\.(?:json|ya?ml))$/i.test(
        relPosix,
      ),
  },
];

/**
 * Legitimate static binary asset types recognized ONLY when BOTH the extension
 * AND authentic magic-byte signature match. A text file disguised under one of
 * these extensions fails the magic check and falls through to full text scanning.
 */
const RECOGNIZED_BINARY_SIGNATURES = new Map([
  ['.png', (buf) => buf.length >= 8 && buf.subarray(0, 8).equals(Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]))],
  ['.jpg', (buf) => buf.length >= 3 && buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff],
  ['.jpeg', (buf) => buf.length >= 3 && buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff],
  [
    '.gif',
    (buf) =>
      buf.length >= 6 &&
      (buf.subarray(0, 6).toString('ascii') === 'GIF87a' ||
        buf.subarray(0, 6).toString('ascii') === 'GIF89a'),
  ],
  [
    '.webp',
    (buf) =>
      buf.length >= 12 &&
      buf.subarray(0, 4).toString('ascii') === 'RIFF' &&
      buf.subarray(8, 12).toString('ascii') === 'WEBP',
  ],
  [
    '.ico',
    (buf) =>
      buf.length >= 4 &&
      buf[0] === 0x00 &&
      buf[1] === 0x00 &&
      (buf[2] === 0x01 || buf[2] === 0x02) &&
      buf[3] === 0x00,
  ],
  ['.woff', (buf) => buf.length >= 4 && buf.subarray(0, 4).toString('ascii') === 'wOFF'],
  ['.woff2', (buf) => buf.length >= 4 && buf.subarray(0, 4).toString('ascii') === 'wOF2'],
  [
    '.ttf',
    (buf) =>
      buf.length >= 4 &&
      (buf.subarray(0, 4).equals(Buffer.from([0x00, 0x01, 0x00, 0x00])) ||
        buf.subarray(0, 4).toString('ascii') === 'true'),
  ],
  ['.otf', (buf) => buf.length >= 4 && buf.subarray(0, 4).toString('ascii') === 'OTTO'],
  ['.wasm', (buf) => buf.length >= 4 && buf.subarray(0, 4).equals(Buffer.from([0x00, 0x61, 0x73, 0x6d]))],
  [
    '.avif',
    (buf) =>
      buf.length >= 12 &&
      buf.subarray(4, 8).toString('ascii') === 'ftyp' &&
      (buf.subarray(8, 12).toString('ascii') === 'avif' ||
        buf.subarray(8, 12).toString('ascii') === 'avis'),
  ],
  ['.pdf', (buf) => buf.length >= 5 && buf.subarray(0, 5).toString('ascii') === '%PDF-'],
]);

/**
 * Static content rules applied to EVERY textual file discovered in `dist/`,
 * regardless of file extension.
 *
 * Limitations (documented transparently): static pattern matching catches known
 * demo markers, dev/proxy leaks, sourcemaps, private-key blocks, and common
 * hardcoded token/Bearer formats, but cannot mathematically guarantee the absence
 * of arbitrary unknown high-entropy secrets.
 */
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
    // Separate linear-time patterns for distinct literal Bearer representations:
    // 1. Headers.set() / Headers.append() calls
    // 2. Header tuple arrays (['Authorization', 'Bearer ...'])
    // 3. Full HTTP headers (plain text, JS/JSON strings, minified) and Authorization
    //    properties/assignments in JS/JSON objects.
    // Preserves legitimate runtime constructions (`Bearer ${token}`, `"Bearer " + token`,
    // `"Bearer ".concat(token)`) because `$` and quote delimiters are excluded from token chars.
    patterns: [
      /\.(?:set|append)\(\s{0,32}['"`]authorization['"`]\s{0,32},\s{0,32}['"`]Bearer[ \t]+[A-Za-z0-9._~+/-]{12,}(?:={0,2})['"`]\s{0,32}\)/gi,
      /\[\s{0,16}['"`]authorization['"`]\s{0,16},\s{0,16}['"`]Bearer[ \t]+[A-Za-z0-9._~+/-]{12,}(?:={0,2})['"`]\s{0,16}\]/gi,
      /(?:^|[^A-Za-z0-9_])(?:\\?['"`])?authorization(?:\\?['"`])?[ \t]{0,16}[:=]\s{0,16}(?:\\?['"`])?Bearer[ \t]+[A-Za-z0-9._~+/-]{12,}(?:={0,2})/gi,
    ],
  },
  {
    ruleId: 'PRIVATE_KEY_MATERIAL',
    category: 'credential',
    pattern: /-----BEGIN (?:[A-Z0-9 ]{1,32} )?PRIVATE KEY-----/g,
  },
  {
    ruleId: 'HARDCODED_PROVIDER_TOKEN',
    category: 'credential',
    pattern:
      /\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-(?:[a-z]{2,12}-)?[A-Za-z0-9_-]{20,}|AIza[A-Za-z0-9_-]{35})\b/g,
  },
];

function toPosix(filePath) {
  return filePath.replace(/\\/g, '/');
}

function isRecognizedLegitimateBinary(relPosix, buf) {
  const ext = extname(relPosix).toLowerCase();
  const checker = RECOGNIZED_BINARY_SIGNATURES.get(ext);
  if (!checker) return false;
  return checker(buf);
}

function tryDecodeUtf8Text(buf) {
  if (buf.includes(0x00)) {
    return null;
  }
  try {
    return UTF8_STRICT_DECODER.decode(buf);
  } catch {
    return null;
  }
}

function collectEntriesRecursively(rootDir, currentDir, acc) {
  let entries;
  try {
    entries = readdirSync(currentDir, { withFileTypes: true });
  } catch {
    const rel = toPosix(relative(rootDir, currentDir)) || '.';
    acc.push({ absPath: currentDir, relPath: rel, kind: 'unreadable' });
    return;
  }

  entries.sort((a, b) => a.name.localeCompare(b.name));

  for (const entry of entries) {
    const fullPath = join(currentDir, entry.name);
    const relPath = toPosix(relative(rootDir, fullPath));

    let stat;
    try {
      stat = lstatSync(fullPath);
    } catch {
      acc.push({ absPath: fullPath, relPath, kind: 'unreadable' });
      continue;
    }

    if (stat.isSymbolicLink()) {
      acc.push({ absPath: fullPath, relPath, kind: 'symlink' });
      continue;
    }

    if (stat.isDirectory()) {
      collectEntriesRecursively(rootDir, fullPath, acc);
      continue;
    }

    if (stat.isFile()) {
      acc.push({ absPath: fullPath, relPath, kind: 'file', size: stat.size });
      continue;
    }

    acc.push({ absPath: fullPath, relPath, kind: 'special' });
  }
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

/**
 * Evaluates either a single-pattern or multi-pattern rule without double-counting
 * overlapping matches from different representations of the same occurrence.
 */
function countRuleMatches(content, rule) {
  if (rule.pattern) {
    return countRegexMatches(content, rule.pattern);
  }
  if (!Array.isArray(rule.patterns) || rule.patterns.length === 0) {
    return 0;
  }

  const spans = [];
  for (const regex of rule.patterns) {
    regex.lastIndex = 0;
    let match = regex.exec(content);
    while (match !== null) {
      const start = match.index;
      const end = start + match[0].length;
      if (end > start) {
        spans.push([start, end]);
      }
      if (regex.lastIndex === 0) break;
      match = regex.exec(content);
    }
  }

  if (spans.length <= 1) {
    return spans.length;
  }

  spans.sort((a, b) => a[0] - b[0] || a[1] - b[1]);
  let distinctCount = 1;
  let currentEnd = spans[0][1];
  for (let i = 1; i < spans.length; i += 1) {
    const [start, end] = spans[i];
    if (start >= currentEnd) {
      distinctCount += 1;
      currentEnd = end;
    } else if (end > currentEnd) {
      currentEnd = end;
    }
  }
  return distinctCount;
}

/**
 * Strips ASCII control characters from displayed relative filenames so untrusted
 * artifact names cannot inject terminal escape sequences or fake log lines.
 */
function sanitizeFilenameForOutput(relPath) {
  let out = '';
  for (let i = 0; i < relPath.length; i += 1) {
    const code = relPath.charCodeAt(i);
    out += code < 0x20 || code === 0x7f ? '?' : relPath[i];
  }
  return out;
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
 * Audits EVERY entry discovered under `distDir` (HTML, JS chunks, CSS, SVG, JSON,
 * YAML/TOML/INI/PEM, extensionless files, assets copied from `public/`, binaries,
 * symlinks, and read errors).
 *
 * SECURITY INVARIANT:
 * Findings NEVER include raw matched text, snippets, token values, or private key
 * lines — only the relative file path, rule identifier, category, and match count.
 */
export function auditProductionBundle(distDir, options = {}) {
  const resolvedDir = resolve(distDir);
  const readFile = typeof options.readFileImpl === 'function' ? options.readFileImpl : readFileSync;
  const violations = [];
  const rejectedFiles = new Set();

  function addViolation(file, ruleId, category, count = 1, trackRejected = true) {
    violations.push({ file, ruleId, category, count });
    if (trackRejected) {
      rejectedFiles.add(file);
    }
  }

  let rootStat;
  try {
    rootStat = existsSync(resolvedDir) ? lstatSync(resolvedDir) : null;
  } catch {
    rootStat = null;
  }

  if (!rootStat || !rootStat.isDirectory() || rootStat.isSymbolicLink()) {
    return {
      ok: false,
      distDir: toPosix(resolvedDir),
      filesDiscovered: 0,
      filesScanned: 0,
      textFilesScanned: 0,
      binaryFilesClassified: 0,
      filesRejected: 0,
      filesSkipped: 0,
      unreadableFiles: 0,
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

  const discoveredEntries = [];
  collectEntriesRecursively(resolvedDir, resolvedDir, discoveredEntries);

  const regularFiles = discoveredEntries.filter((entry) => entry.kind === 'file');
  const regularRelPaths = regularFiles.map((entry) => entry.relPath);

  if (!regularRelPaths.includes('index.html')) {
    addViolation('index.html', 'MISSING_INDEX_HTML', 'structure', 1, false);
  }

  const jsChunks = regularRelPaths.filter(
    (relPath) => relPath.startsWith('assets/') && /\.[cm]?js$/.test(relPath),
  );
  if (jsChunks.length === 0) {
    addViolation('assets/', 'MISSING_JS_CHUNKS', 'structure', 1, false);
  }

  const forbiddenLiterals = Array.isArray(options.forbiddenLiterals)
    ? options.forbiddenLiterals.filter((value) => typeof value === 'string' && value.length > 0)
    : [];

  let textFilesScanned = 0;
  let binaryFilesClassified = 0;
  let unreadableFiles = 0;

  for (const entry of discoveredEntries) {
    const { absPath, relPath, kind } = entry;

    if (kind === 'symlink') {
      addViolation(relPath, 'FORBIDDEN_SYMLINK', 'structure', 1);
      continue;
    }

    if (kind === 'special') {
      addViolation(relPath, 'FORBIDDEN_SPECIAL_ENTRY', 'structure', 1);
      continue;
    }

    if (kind === 'unreadable') {
      unreadableFiles += 1;
      addViolation(relPath, 'UNREADABLE_FILE', 'read-error', 1);
      continue;
    }

    for (const fileRule of FORBIDDEN_FILENAME_RULES) {
      if (fileRule.test(relPath)) {
        addViolation(relPath, fileRule.ruleId, fileRule.category, 1);
      }
    }

    if (typeof entry.size === 'number' && entry.size > MAX_AUDITED_FILE_BYTES) {
      addViolation(relPath, 'UNSUPPORTED_OVERSIZED_FILE', 'unsupported', 1);
      continue;
    }

    let rawBuffer;
    try {
      const readResult = readFile(absPath);
      rawBuffer = Buffer.isBuffer(readResult) ? readResult : Buffer.from(String(readResult), 'utf8');
    } catch {
      unreadableFiles += 1;
      addViolation(relPath, 'UNREADABLE_FILE', 'read-error', 1);
      continue;
    }

    if (isRecognizedLegitimateBinary(relPath, rawBuffer)) {
      binaryFilesClassified += 1;
      continue;
    }

    const decodedText = tryDecodeUtf8Text(rawBuffer);
    if (decodedText === null) {
      addViolation(relPath, 'UNSUPPORTED_BINARY_FILE', 'unsupported', 1);
      continue;
    }

    textFilesScanned += 1;

    for (const rule of CONTENT_RULES) {
      const count = countRuleMatches(decodedText, rule);
      if (count > 0) {
        addViolation(relPath, rule.ruleId, rule.category, count);
      }
    }

    for (let literalIndex = 0; literalIndex < forbiddenLiterals.length; literalIndex += 1) {
      const count = countLiteralOccurrences(decodedText, forbiddenLiterals[literalIndex]);
      if (count > 0) {
        addViolation(relPath, `FORBIDDEN_CANARY_${literalIndex + 1}`, 'isolation', count);
      }
    }
  }

  return {
    ok: violations.length === 0,
    distDir: toPosix(resolvedDir),
    filesDiscovered: discoveredEntries.length,
    filesScanned: textFilesScanned,
    textFilesScanned,
    binaryFilesClassified,
    filesRejected: rejectedFiles.size,
    filesSkipped: binaryFilesClassified,
    unreadableFiles,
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
      `BUNDLE_AUDIT_PASS: discovered=${report.filesDiscovered} textScanned=${report.textFilesScanned} binaries=${report.binaryFilesClassified} skipped=${report.filesSkipped} unreadable=${report.unreadableFiles} jsChunks=${report.jsChunks} violations=0`,
    );
    process.exit(0);
  }

  console.error(
    `BUNDLE_AUDIT_FAIL: found ${report.violations.length} violation(s) across ${report.filesDiscovered} discovered file(s) (textScanned=${report.textFilesScanned}, binaries=${report.binaryFilesClassified}, rejected=${report.filesRejected}, unreadable=${report.unreadableFiles}):`,
  );
  for (const finding of report.violations) {
    console.error(
      `  - [${finding.category}:${finding.ruleId}] ${sanitizeFilenameForOutput(finding.file)} (matches=${finding.count})`,
    );
  }
  process.exit(1);
}
