import { posix, win32 } from 'node:path';
import type { Plugin } from 'vite';

export const PROD_DEMO_STUB_ID = '\0docgen-prod-demo-disabled';

const ALLOWED_BRIDGE_IMPORTER_REL = 'src/services/api/docgenClient.ts';
const ALLOWED_BRIDGE_TARGET_REL = 'src/services/api/demoClientBridge.ts';
const ALLOWED_BRIDGE_TARGET_REL_NO_EXT = 'src/services/api/demoClientBridge';

function stripQueryAndHash(filePath: string): string {
  return filePath.split(/[?#]/, 1)[0] ?? filePath;
}

function isWindowsAbsolutePath(rawPath: string): boolean {
  return /^[A-Za-z]:[\\/]/.test(rawPath) || rawPath.startsWith('\\\\');
}

function isPosixAbsolutePath(rawPath: string): boolean {
  return rawPath.startsWith('/');
}

/**
 * Strips Vite query/hash suffixes and normalizes slashes to POSIX `/` for safe
 * diagnostic reporting and specifier inspection.
 */
export function normalizePosixPath(filePath: string): string {
  return stripQueryAndHash(filePath).replace(/\\/g, '/');
}

/**
 * Canonicalizes a filesystem path according to its own platform syntax (`win32` vs `posix`)
 * rather than blindly applying the host OS's `path.resolve()`.
 * - Collapses `.` and `..` segments cleanly.
 * - Normalizes Windows backslashes to `/` and lowercases Windows drive letters (`C:` -> `c:`).
 * - Strips trailing slashes (except root `/`).
 */
export function canonicalizeFilesystemPath(filePath: string, preferWindows = false): string {
  const cleaned = stripQueryAndHash(filePath);
  if (!cleaned) return '';

  const useWin = isWindowsAbsolutePath(cleaned) || (preferWindows && !isPosixAbsolutePath(cleaned));
  if (useWin) {
    const normalizedWin = win32.normalize(cleaned.replace(/\//g, '\\'));
    const forward = normalizedWin.replace(/\\/g, '/').replace(/\/+$/, '');
    return /^[A-Za-z]:/.test(forward)
      ? `${forward[0]!.toLowerCase()}${forward.slice(1)}`
      : forward;
  }

  const normalizedPosix = posix.normalize(cleaned.replace(/\\/g, '/'));
  return normalizedPosix.length > 1 ? normalizedPosix.replace(/\/+$/, '') : normalizedPosix;
}

function resolveRelativeToCanonicalDir(dirCanon: string, relSource: string, isWinRoot: boolean): string {
  const cleaned = stripQueryAndHash(relSource);
  if (isWinRoot) {
    const joined = win32.resolve(dirCanon.replace(/\//g, '\\'), cleaned.replace(/\//g, '\\'));
    return canonicalizeFilesystemPath(joined, true);
  }
  return canonicalizeFilesystemPath(posix.resolve(dirCanon, cleaned), false);
}

/**
 * Returns true ONLY for the single permitted build-time cut edge:
 * `<guiRoot>/src/services/api/docgenClient.ts -> <guiRoot>/src/services/api/demoClientBridge(.ts)`.
 *
 * SECURITY INVARIANT (P2-02):
 * Validates EXACT canonical equality of BOTH the importer and the target against
 * the canonical frontend root (`guiRoot`) using platform-appropriate path semantics
 * (`win32` vs `posix`). Never uses partial suffix (`endsWith`) matching, so nested,
 * duplicated, sibling, or external files named `docgenClient.ts` can never receive
 * the production stub.
 */
export function isAllowedDemoBridgeEdge(
  source: string,
  importer: string | undefined,
  guiRoot: string,
): boolean {
  if (!source || !importer || !guiRoot) return false;

  const winRoot = isWindowsAbsolutePath(guiRoot);
  const rootCanon = canonicalizeFilesystemPath(guiRoot, winRoot);
  if (!rootCanon) return false;

  // Reject foreign-platform importers immediately (e.g. POSIX importer against Windows root or vice versa).
  const importerCleaned = stripQueryAndHash(importer);
  if (winRoot && !isWindowsAbsolutePath(importerCleaned)) return false;
  if (!winRoot && !isPosixAbsolutePath(importerCleaned)) return false;

  const importerCanon = canonicalizeFilesystemPath(importerCleaned, winRoot);
  const expectedImporter = `${rootCanon}/${ALLOWED_BRIDGE_IMPORTER_REL}`;
  if (importerCanon !== expectedImporter) {
    return false;
  }

  const expectedTargetWithExt = `${rootCanon}/${ALLOWED_BRIDGE_TARGET_REL}`;
  const expectedTargetNoExt = `${rootCanon}/${ALLOWED_BRIDGE_TARGET_REL_NO_EXT}`;

  const sourceCleaned = stripQueryAndHash(source);
  let resolvedTarget: string;

  if (sourceCleaned.startsWith('@/')) {
    const aliasRel = sourceCleaned.slice(2);
    resolvedTarget = resolveRelativeToCanonicalDir(`${rootCanon}/src`, aliasRel, winRoot);
  } else if (sourceCleaned.startsWith('./') || sourceCleaned.startsWith('../')) {
    const importerDir = `${rootCanon}/src/services/api`;
    resolvedTarget = resolveRelativeToCanonicalDir(importerDir, sourceCleaned, winRoot);
  } else if (winRoot && isWindowsAbsolutePath(sourceCleaned)) {
    resolvedTarget = canonicalizeFilesystemPath(sourceCleaned, true);
  } else if (!winRoot && isPosixAbsolutePath(sourceCleaned)) {
    resolvedTarget = canonicalizeFilesystemPath(sourceCleaned, false);
  } else {
    return false;
  }

  return resolvedTarget === expectedTargetWithExt || resolvedTarget === expectedTargetNoExt;
}

/**
 * Checks whether a module path or specifier targets dev-only or demo-only code
 * that must never enter a production Rollup bundle.
 */
export function isForbiddenProductionModule(idOrSource: string, guiRoot: string): boolean {
  if (!idOrSource || idOrSource === PROD_DEMO_STUB_ID || idOrSource.startsWith('\0')) {
    return false;
  }

  const winRoot = isWindowsAbsolutePath(guiRoot);
  const rootCanon = canonicalizeFilesystemPath(guiRoot, winRoot);
  const normalized = normalizePosixPath(idOrSource);

  // Never misclassify third-party packages in node_modules.
  if (normalized.includes('/node_modules/')) {
    return false;
  }

  // Exact workspace-rooted canonical checks (handles both Windows and POSIX absolute paths).
  const cleaned = stripQueryAndHash(idOrSource);
  if (isWindowsAbsolutePath(cleaned) || isPosixAbsolutePath(cleaned)) {
    const idCanon = canonicalizeFilesystemPath(cleaned, isWindowsAbsolutePath(cleaned));
    if (
      idCanon.startsWith(`${rootCanon}/src/services/mocks/`) ||
      idCanon === `${rootCanon}/src/services/mocks` ||
      idCanon.startsWith(`${rootCanon}/dev/`) ||
      idCanon === `${rootCanon}/dev` ||
      idCanon === `${rootCanon}/${ALLOWED_BRIDGE_TARGET_REL}` ||
      idCanon === `${rootCanon}/${ALLOWED_BRIDGE_TARGET_REL_NO_EXT}`
    ) {
      return true;
    }
  }

  // Specifier & relative-path checks (catches direct, indirect, and dynamic imports).
  return (
    /(^|\/)@?\/?services\/mocks(\/|$)/.test(normalized) ||
    /(^|\/)src\/services\/mocks(\/|$)/.test(normalized) ||
    /(^|\/)dev\/serverDiscovery(\.[cm]?[jt]s)?$/.test(normalized) ||
    /(^|\/)serverDiscovery(\.[cm]?[jt]s)?$/.test(normalized) ||
    /(^|\/)demoFixtures(\.[cm]?[jt]s)?$/.test(normalized) ||
    /(^|\/)demoClient(\.[cm]?[jt]s)?$/.test(normalized) ||
    /(^|\/)demoClientBridge(\.[cm]?[jt]s)?$/.test(normalized)
  );
}

export interface BundleEntryLike {
  type: 'chunk' | 'asset';
  fileName: string;
  moduleIds?: readonly string[];
  code?: string;
}

export interface StructuralBundleViolation {
  fileName: string;
  ruleId: string;
  detail: string;
}

/**
 * Audits Rollup's generated chunks and assets structurally before files hit disk.
 */
export function inspectRollupBundleEntries(
  entries: readonly BundleEntryLike[],
  guiRoot: string,
): StructuralBundleViolation[] {
  const violations: StructuralBundleViolation[] = [];

  for (const entry of entries) {
    const fileName = normalizePosixPath(entry.fileName);

    if (entry.type === 'asset') {
      if (fileName.endsWith('.map')) {
        violations.push({
          fileName,
          ruleId: 'NO_SOURCEMAP_ASSET',
          detail: 'External sourcemap emitted into production bundle',
        });
      }
      continue;
    }

    const moduleIds = entry.moduleIds ?? [];
    for (const moduleId of moduleIds) {
      if (isForbiddenProductionModule(moduleId, guiRoot)) {
        violations.push({
          fileName,
          ruleId: 'FORBIDDEN_MODULE_IN_CHUNK',
          detail: `Forbidden dev/demo module included in production chunk: ${normalizePosixPath(moduleId)}`,
        });
      }
    }

    if (entry.code && /[#@]\s*sourceMappingURL\s*=/.test(entry.code)) {
      violations.push({
        fileName,
        ruleId: 'NO_SOURCEMAP_DIRECTIVE',
        detail: 'Inline or external sourceMappingURL directive found in production chunk',
      });
    }
  }

  return violations;
}

/**
 * Layer 2 (build-time) production isolation plugin for Vite/Rollup:
 * - Cuts ONLY the exact canonical `<guiRoot>/src/services/api/docgenClient.ts -> demoClientBridge` edge.
 * - Fails the build immediately (without stubbing/masking) if ANY other direct,
 *   indirect, or dynamic import targets `src/services/mocks/**`, `dev/**`,
 *   `serverDiscovery`, or `demoClientBridge`.
 * - Verifies all emitted chunks and assets in `generateBundle` for forbidden
 *   module IDs and sourcemaps.
 */
export function createProductionIsolationPlugin(guiRoot: string): Plugin {
  return {
    name: 'docgen-production-isolation',
    apply: 'build',
    enforce: 'pre',

    async resolveId(source, importer, options) {
      if (source === PROD_DEMO_STUB_ID) {
        return PROD_DEMO_STUB_ID;
      }

      if (isAllowedDemoBridgeEdge(source, importer, guiRoot)) {
        return PROD_DEMO_STUB_ID;
      }

      if (isForbiddenProductionModule(source, guiRoot)) {
        this.error(
          `Forbidden dev/demo import "${source}" from "${normalizePosixPath(importer ?? '<entry>')}" is not allowed in production builds.`,
        );
      }

      if (importer && !importer.startsWith('\0')) {
        const resolved = await this.resolve(source, importer, { ...options, skipSelf: true });
        if (resolved && isForbiddenProductionModule(resolved.id, guiRoot)) {
          this.error(
            `Forbidden dev/demo module "${normalizePosixPath(resolved.id)}" resolved from "${normalizePosixPath(importer)}" is not allowed in production builds.`,
          );
        }
      }

      return null;
    },

    load(id) {
      if (id === PROD_DEMO_STUB_ID) {
        return [
          'export function createDevDemoClient() {',
          "  throw new Error('Demo mode is unavailable in production builds.');",
          '}',
        ].join('\n');
      }

      if (isForbiddenProductionModule(id, guiRoot)) {
        this.error(
          `Forbidden dev/demo module "${normalizePosixPath(id)}" cannot be loaded during a production build.`,
        );
      }

      return null;
    },

    generateBundle(_options, bundle) {
      const entries: BundleEntryLike[] = Object.values(bundle).map((item) =>
        item.type === 'chunk'
          ? {
              type: 'chunk',
              fileName: item.fileName,
              moduleIds: item.moduleIds,
              code: item.code,
            }
          : {
              type: 'asset',
              fileName: item.fileName,
            },
      );

      const violations = inspectRollupBundleEntries(entries, guiRoot);
      if (violations.length > 0) {
        const summary = violations.map((v) => `[${v.ruleId}] ${v.fileName}: ${v.detail}`).join('\n');
        this.error(`Production bundle isolation audit failed:\n${summary}`);
      }
    },
  };
}
