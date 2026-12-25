import { resolve } from 'node:path';
import type { Plugin } from 'vite';

export const PROD_DEMO_STUB_ID = '\0docgen-prod-demo-disabled';

const ALLOWED_BRIDGE_IMPORTER_SUFFIX = '/src/services/api/docgenClient.ts';
const ALLOWED_BRIDGE_SPECIFIERS = new Set([
  './demoClientBridge',
  './demoClientBridge.ts',
  '@/services/api/demoClientBridge',
  '@/services/api/demoClientBridge.ts',
]);

export function normalizePosixPath(filePath: string): string {
  const withoutQuery = filePath.split(/[?#]/, 1)[0] ?? filePath;
  return withoutQuery.replace(/\\/g, '/');
}

/**
 * Returns true ONLY for the single permitted build-time cut edge:
 * `gui/src/services/api/docgenClient.ts -> ./demoClientBridge`.
 * Any other file importing the bridge or any mock/dev module is NOT stubbed and
 * must fail the production build explicitly.
 */
export function isAllowedDemoBridgeEdge(
  source: string,
  importer: string | undefined,
  guiRoot: string,
): boolean {
  if (!importer) return false;
  const normalizedImporter = normalizePosixPath(importer);
  const normalizedRoot = normalizePosixPath(resolve(guiRoot)).replace(/\/+$/, '');
  const expectedImporter = `${normalizedRoot}${ALLOWED_BRIDGE_IMPORTER_SUFFIX}`;

  if (normalizedImporter !== expectedImporter && !normalizedImporter.endsWith(ALLOWED_BRIDGE_IMPORTER_SUFFIX)) {
    return false;
  }

  const normalizedSource = normalizePosixPath(source);
  if (ALLOWED_BRIDGE_SPECIFIERS.has(normalizedSource)) {
    return true;
  }

  const expectedBridge = `${normalizedRoot}/src/services/api/demoClientBridge.ts`;
  const expectedBridgeNoExt = `${normalizedRoot}/src/services/api/demoClientBridge`;
  return normalizedSource === expectedBridge || normalizedSource === expectedBridgeNoExt;
}

/**
 * Checks whether a module path or specifier targets dev-only or demo-only code
 * that must never enter a production Rollup bundle.
 */
export function isForbiddenProductionModule(idOrSource: string, guiRoot: string): boolean {
  if (!idOrSource || idOrSource === PROD_DEMO_STUB_ID || idOrSource.startsWith('\0')) {
    return false;
  }

  const normalized = normalizePosixPath(idOrSource);
  const normalizedRoot = normalizePosixPath(resolve(guiRoot)).replace(/\/+$/, '');

  // Never misclassify third-party packages in node_modules.
  if (normalized.includes('/node_modules/')) {
    return false;
  }

  // Exact workspace-rooted checks (handles both Windows and POSIX absolute paths).
  if (
    normalized.startsWith(`${normalizedRoot}/src/services/mocks/`) ||
    normalized === `${normalizedRoot}/src/services/mocks` ||
    normalized.startsWith(`${normalizedRoot}/dev/`) ||
    normalized === `${normalizedRoot}/dev` ||
    normalized === `${normalizedRoot}/src/services/api/demoClientBridge.ts` ||
    normalized === `${normalizedRoot}/src/services/api/demoClientBridge`
  ) {
    return true;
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
 * - Cuts ONLY the single allowed `docgenClient.ts -> ./demoClientBridge` edge.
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
