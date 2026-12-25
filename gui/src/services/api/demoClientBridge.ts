import type { ApiRuntimeConfig } from './config';
import type { DocGenApiClient } from './docgenClient';
import { createDemoDocGenClient } from '@/services/mocks/demoClient';

/**
 * Single controlled dev/test boundary between `createDocGenClient` and the
 * development-only mock client (`@/services/mocks/demoClient`).
 *
 * During production builds (`vite build`), `vite.config.ts` replaces ONLY the
 * `docgenClient.ts -> ./demoClientBridge` edge with a production guard stub and
 * fails the build if any other module attempts to import this bridge or any file
 * under `src/services/mocks/**` or `dev/**`.
 */
export function createDevDemoClient(config: ApiRuntimeConfig): DocGenApiClient {
  return createDemoDocGenClient(config);
}
