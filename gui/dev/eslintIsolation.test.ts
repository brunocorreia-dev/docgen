// @vitest-environment node
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { ESLint } from 'eslint';
import { describe, expect, it } from 'vitest';

const GUI_ROOT = resolve(fileURLToPath(new URL('..', import.meta.url)));

describe('P2-03 — Layer 1 ESLint production isolation and security rules', () => {
  const eslint = new ESLint({ cwd: GUI_ROOT });

  async function lintSnippet(relFilePath: string, code: string) {
    const results = await eslint.lintText(code, {
      filePath: join(GUI_ROOT, relFilePath),
    });
    return results[0]?.messages ?? [];
  }

  it('blocks static imports of demoFixtures, demoClient, demoClientBridge, and serverDiscovery in production source files', async () => {
    const demoFixturesMsgs = await lintSnippet(
      'src/features/overview/OverviewPage.tsx',
      "import { DEMO_OVERVIEW_SNAPSHOT } from '@/services/mocks/demoFixtures';\nexport const x = DEMO_OVERVIEW_SNAPSHOT;\n",
    );
    expect(demoFixturesMsgs.some((m) => m.ruleId === 'no-restricted-imports')).toBe(true);

    const bridgeMsgs = await lintSnippet(
      'src/features/tasks/TaskDetailPage.tsx',
      "import { createDevDemoClient } from '@/services/api/demoClientBridge';\nexport const x = createDevDemoClient;\n",
    );
    expect(bridgeMsgs.some((m) => m.ruleId === 'no-restricted-imports')).toBe(true);

    const discoveryMsgs = await lintSnippet(
      'src/services/api/httpClient.ts',
      "import { readServerDiscovery } from '../../../dev/serverDiscovery';\nexport const x = readServerDiscovery;\n",
    );
    expect(discoveryMsgs.some((m) => m.ruleId === 'no-restricted-imports')).toBe(true);
  });

  it('blocks dynamic import() targeting mocks, bridge, or serverDiscovery in production source files', async () => {
    const dynamicMockMsgs = await lintSnippet(
      'src/features/tasks/TaskDetailPage.tsx',
      "export async function bad() {\n  return import('@/services/mocks/demoFixtures');\n}\n",
    );
    expect(dynamicMockMsgs.some((m) => m.ruleId === 'no-restricted-syntax')).toBe(true);

    const dynamicDiscoveryMsgs = await lintSnippet(
      'src/services/api/httpClient.ts',
      "export async function bad() {\n  return import('../../../dev/serverDiscovery');\n}\n",
    );
    expect(dynamicDiscoveryMsgs.some((m) => m.ruleId === 'no-restricted-syntax')).toBe(true);
  });

  it('blocks dangerouslySetInnerHTML in React components (D-13 untrusted text boundary)', async () => {
    const htmlMsgs = await lintSnippet(
      'src/components/shared/UnsafePreview.tsx',
      'export function UnsafePreview({ html }: { html: string }) {\n  return <div dangerouslySetInnerHTML={{ __html: html }} />;\n}\n',
    );
    expect(htmlMsgs.some((m) => m.ruleId === 'react-dom/no-dangerously-set-innerhtml')).toBe(true);
  });

  it('allows docgenClient.ts to import ONLY ./demoClientBridge while still forbidding direct demoFixtures imports', async () => {
    const allowedMsgs = await lintSnippet(
      'src/services/api/docgenClient.ts',
      "import { createDevDemoClient } from './demoClientBridge';\nexport const bridge = createDevDemoClient;\n",
    );
    expect(allowedMsgs.filter((m) => m.severity === 2)).toEqual([]);

    const forbiddenMsgs = await lintSnippet(
      'src/services/api/docgenClient.ts',
      "import { DEMO_OVERVIEW_SNAPSHOT } from '@/services/mocks/demoFixtures';\nexport const leak = DEMO_OVERVIEW_SNAPSHOT;\n",
    );
    expect(forbiddenMsgs.some((m) => m.ruleId === 'no-restricted-imports')).toBe(true);
  });
});
