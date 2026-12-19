import type { DocGenApiClient } from '@/services/api/docgenClient';

/**
 * Builds a complete live-mode DocGenApiClient stub for unit/integration tests so
 * individual test suites only need to override the specific methods they exercise.
 */
export function createStubLiveClient(
  overrides: Partial<DocGenApiClient> = {},
): DocGenApiClient {
  const unimplemented = () => Promise.reject(new Error('Method not stubbed for this test'));
  return {
    mode: 'live',
    baseUrl: 'http://127.0.0.1:8080',
    getOverview: unimplemented,
    listProjects: unimplemented,
    getProject: unimplemented,
    registerProject: unimplemented,
    listTasks: unimplemented,
    getTask: unimplemented,
    approveTask: unimplemented,
    cancelTask: unimplemented,
    resumeTask: unimplemented,
    listExecutions: unimplemented,
    getExecution: unimplemented,
    listAgents: unimplemented,
    listReviews: unimplemented,
    getReview: unimplemented,
    getProjectArchitecture: unimplemented,
    listDocuments: unimplemented,
    getDocument: unimplemented,
    ...overrides,
  };
}
