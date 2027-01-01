import js from '@eslint/js';
import globals from 'globals';
import reactDom from 'eslint-plugin-react-dom';
import reactHooks from 'eslint-plugin-react-hooks';
import reactRefresh from 'eslint-plugin-react-refresh';
import reactX from 'eslint-plugin-react-x';
import tseslint from 'typescript-eslint';

const FORBIDDEN_DEV_DEMO_IMPORT_PATTERNS = [
  {
    group: [
      '@/services/mocks',
      '@/services/mocks/*',
      '**/services/mocks',
      '**/services/mocks/*',
      '**/demoFixtures',
      '**/demoFixtures.*',
      '**/demoClient',
      '**/demoClient.*',
    ],
    message:
      'Production frontend modules must not import dev/demo fixtures or DemoDocGenClient directly.',
  },
  {
    group: ['**/dev/*', '**/serverDiscovery', '**/serverDiscovery.*'],
    message:
      'Browser code must never import Node-only dev proxy or serverDiscovery modules.',
  },
];

const FORBIDDEN_DEMO_BRIDGE_PATTERNS = [
  ...FORBIDDEN_DEV_DEMO_IMPORT_PATTERNS,
  {
    group: ['./demoClientBridge', './demoClientBridge.*', '**/demoClientBridge', '**/demoClientBridge.*'],
    message:
      'Only src/services/api/docgenClient.ts may reference the build-time demoClientBridge boundary.',
  },
];

const FORBIDDEN_DYNAMIC_IMPORT_SELECTOR =
  'ImportExpression[source.value=/(?:services\\/mocks|demoFixtures|demoClient|demoClientBridge|serverDiscovery|(?:^|\\/)dev\\/)/]';

export default tseslint.config(
  {
    ignores: [
      'dist/**',
      'coverage/**',
      'reports/**',
      'playwright-report/**',
      'test-results/**',
      'node_modules/**',
    ],
  },
  js.configs.recommended,
  ...tseslint.configs.recommended,
  {
    files: ['src/**/*.{ts,tsx}'],
    ignores: ['src/**/*.test.{ts,tsx}', 'src/test/**'],
    extends: [
      reactX.configs['recommended-typescript'],
      reactX.configs['disable-conflict-eslint-plugin-react-hooks'],
      reactDom.configs.recommended,
    ],
    languageOptions: {
      ecmaVersion: 2022,
      globals: {
        ...globals.browser,
      },
    },
    plugins: {
      'react-hooks': reactHooks,
      'react-refresh': reactRefresh,
    },
    rules: {
      'react-hooks/rules-of-hooks': 'error',
      'react-hooks/exhaustive-deps': 'error',
      'react-refresh/only-export-components': ['error', { allowConstantExport: true }],
      'react-dom/no-dangerously-set-innerhtml': 'error',
      'react-dom/no-script-url': 'error',
      'react-dom/no-unsafe-target-blank': 'error',
      // Keep standard React 19 context APIs, audited context-reset effects, and static read-only lists clean;
      // react-hooks/exhaustive-deps is the single authoritative owner of hook dependency checks.
      'react-x/exhaustive-deps': 'off',
      'react-x/no-context-provider': 'off',
      'react-x/no-use-context': 'off',
      'react-x/set-state-in-effect': 'off',
      'react-x/no-array-index-key': 'off',
      '@typescript-eslint/no-unused-vars': [
        'error',
        { argsIgnorePattern: '^_', varsIgnorePattern: '^_', caughtErrorsIgnorePattern: '^_' },
      ],
    },
  },
  // AppProviders intentionally co-exports WorkspaceProvider with useWorkspace and query/SSE helpers.
  {
    files: ['src/app/providers/AppProviders.tsx'],
    rules: {
      'react-refresh/only-export-components': 'off',
    },
  },
  // Layer 1 (P2-03): forbid production source imports of dev/demo/bridge modules (static & dynamic).
  {
    files: ['src/**/*.{ts,tsx}'],
    ignores: [
      'src/**/*.test.{ts,tsx}',
      'src/test/**',
      'src/services/mocks/**',
      'src/services/api/demoClientBridge.ts',
      'src/services/api/docgenClient.ts',
    ],
    rules: {
      'no-restricted-imports': ['error', { patterns: FORBIDDEN_DEMO_BRIDGE_PATTERNS }],
      'no-restricted-syntax': [
        'error',
        {
          selector: FORBIDDEN_DYNAMIC_IMPORT_SELECTOR,
          message:
            'Dynamic imports of dev/demo/serverDiscovery modules are forbidden in production source files.',
        },
      ],
    },
  },
  // docgenClient.ts may import ONLY ./demoClientBridge, never mocks or dev/* directly.
  {
    files: ['src/services/api/docgenClient.ts'],
    rules: {
      'no-restricted-imports': ['error', { patterns: FORBIDDEN_DEV_DEMO_IMPORT_PATTERNS }],
      'no-restricted-syntax': [
        'error',
        {
          selector: FORBIDDEN_DYNAMIC_IMPORT_SELECTOR,
          message:
            'Dynamic imports of dev/demo/serverDiscovery modules are forbidden in docgenClient.ts.',
        },
      ],
    },
  },
  // Tests in src/ (Vitest + RTL)
  {
    files: ['src/**/*.test.{ts,tsx}', 'src/test/**/*.{ts,tsx}'],
    languageOptions: {
      ecmaVersion: 2022,
      globals: {
        ...globals.browser,
        ...globals.node,
      },
    },
    plugins: {
      'react-hooks': reactHooks,
    },
    rules: {
      'react-hooks/rules-of-hooks': 'error',
      'react-hooks/exhaustive-deps': 'error',
      '@typescript-eslint/no-unused-vars': [
        'error',
        { argsIgnorePattern: '^_', varsIgnorePattern: '^_', caughtErrorsIgnorePattern: '^_' },
      ],
    },
  },
  // Node-side tooling, Vite/Vitest/Playwright configs, E2E specs, and build audit scripts
  {
    files: [
      'vite.config.ts',
      'vitest.config.ts',
      'playwright.config.ts',
      'eslint.config.js',
      'dev/**/*.ts',
      'e2e/**/*.ts',
      'scripts/**/*.{js,mjs,ts,d.mts}',
    ],
    languageOptions: {
      ecmaVersion: 2022,
      globals: {
        ...globals.node,
      },
    },
    rules: {
      '@typescript-eslint/no-unused-vars': [
        'error',
        { argsIgnorePattern: '^_', varsIgnorePattern: '^_', caughtErrorsIgnorePattern: '^_' },
      ],
    },
  },
);
