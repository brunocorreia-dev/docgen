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
    createSession: unimplemented,
    deleteSession: unimplemented,
    getOverview: unimplemented,
    listProjects: unimplemented,
    getProject: unimplemented,
    registerProject: unimplemented,
    updateProject: unimplemented,
    removeProject: unimplemented,
    listTasks: unimplemented,
    createTask: unimplemented,
    getTask: unimplemented,
    listTaskActivity: unimplemented,
    listTaskOperations: () => Promise.resolve({ data: [], source: 'live' }),
    getTaskOperation: unimplemented,
    approveTask: unimplemented,
    rejectTask: unimplemented,
    cancelTask: unimplemented,
    resumeTask: unimplemented,
    executeTask: unimplemented,
    replanTask: unimplemented,
    debugTask: unimplemented,
    listTaskExecutions: unimplemented,
    listExecutions: unimplemented,
    listExecutionsPage: async (filters, _options, signal) => {
      if (overrides.listExecutions) {
        const res = await overrides.listExecutions(filters, signal);
        return {
          data: { items: res.data, nextCursor: null, scannedTasks: res.data.length },
          source: res.source,
        };
      }
      return unimplemented();
    },
    getExecution: unimplemented,
    getExecutionLog: unimplemented,
    listAgents: unimplemented,
    listTaskReviews: unimplemented,
    getTaskReview: unimplemented,
    requestTaskReview: unimplemented,
    getProjectCommands: () =>
      Promise.resolve({ data: { enabled: false, commands: [] }, source: 'live' }),
    listProjectAnalyses: () => Promise.resolve({ data: [], source: 'live' }),
    startProjectAnalysis: unimplemented,
    getProjectAnalysis: unimplemented,
    cancelProjectAnalysis: unimplemented,
    getProjectArchitecture: unimplemented,
    getProjectDependencies: unimplemented,
    searchProjectSnippets: unimplemented,
    listDocuments: unimplemented,
    getDocument: unimplemented,
    getMemoryOverview: unimplemented,
    listMemoryEntries: unimplemented,
    getMemoryEntry: unimplemented,
    createMemoryNote: unimplemented,
    connectObsidianVault: unimplemented,
    disconnectObsidianVault: unimplemented,
    syncObsidianVault: unimplemented,
    updateMemoryEntry: unimplemented,
    approveMemoryNote: unimplemented,
    rejectMemoryNote: unimplemented,
    deleteMemoryEntry: unimplemented,
    listModelProviders: unimplemented,
    selectModel: unimplemented,
    getSettings: unimplemented,
    updateSettings: unimplemented,
    ...overrides,
  };
}
