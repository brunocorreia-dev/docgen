import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';
import { ApiError } from '@/services/api/errors';
import { DEMO_OVERVIEW_SNAPSHOT, DEMO_PROJECT_ARCHITECTURES } from '@/services/mocks/demoFixtures';
import { createStubLiveClient } from '@/test/stubClient';
import type { ProjectAnalysis } from '@/types/domain';

function renderArchitectureApp() {
  const apiClient = createDocGenClient({
    baseUrl: 'http://127.0.0.1:8080',
    dataMode: 'demo',
    requestTimeoutMs: 5_000,
  });
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  return render(
    <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
      <MemoryRouter initialEntries={['/architecture']}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );
}

describe('Architecture feature', () => {
  it('renders analyzed components, filters relationships on selection, and never fabricates data for unanalyzed projects', async () => {
    const user = userEvent.setup();
    renderArchitectureApp();

    const main = screen.getByRole('main');
    expect(
      await within(main).findByRole('button', { name: /DocGen Backend Core/i }),
    ).toBeInTheDocument();
    expect(within(main).getByRole('button', { name: /DocGen AI Engine/i })).toBeInTheDocument();

    // Selecting Local Web GUI narrows relationships strictly to edges touching that component
    await user.click(within(main).getByRole('button', { name: /Local Web GUI/i }));
    const relList = within(main).getByRole('list', { name: /component relationships/i });
    expect(within(relList).getAllByRole('listitem')).toHaveLength(1);
    expect(within(relList).getByText('CONSUMES_API')).toBeInTheDocument();

    // Switch to unanalyzed project -> must show transparent empty state with zero fabricated components
    await user.selectOptions(
      within(main).getByLabelText('Select project for architecture'),
      'proj-billing-api',
    );

    await waitFor(() => {
      expect(within(main).getByText('Architecture data not available yet')).toBeInTheDocument();
    });
    expect(within(main).queryByText('DocGen Backend Core')).not.toBeInTheDocument();
  });

  it('searches project code snippets via B6 snippet search panel', async () => {
    const user = userEvent.setup();
    renderArchitectureApp();

    const main = screen.getByRole('main');
    const searchInput = await within(main).findByLabelText(/search project code snippets/i);
    await user.type(searchInput, 'architecture');
    await user.click(within(main).getByRole('button', { name: /search snippets/i }));

    expect(
      await within(main).findByRole('list', { name: /matched code snippets/i }),
    ).toBeInTheDocument();
  });

  it('manages 0.7.0-draft AI Analyses: displays report.context privacy audit, maps unknown stage to "working", handles 409 INVALID_STATE, and cancels active runs', async () => {
    const user = userEvent.setup();
    const project = DEMO_OVERVIEW_SNAPSHOT.projects[0]!;
    const arch = DEMO_PROJECT_ARCHITECTURES[project.id]!;

    const completedRun: ProjectAnalysis = {
      id: 'an-done-1',
      projectId: project.id,
      model: 'qwen3:8b',
      state: 'SUCCEEDED',
      progress: null,
      report: {
        id: 'rep-1',
        projectId: project.id,
        operationId: 'op-an-1',
        createdAt: '2026-12-24T11:01:00Z',
        model: 'qwen3:8b',
        promptVersion: '2',
        narrative: {
          summary: 'Clean Java + React split.',
          architecture: 'Local REST/SSE backend serving the browser GUI.',
          components: [],
          observations: [],
        },
        facts: {
          languages: [{ name: 'Java', files: 12, lines: 840 }],
          manifests: [],
          technologies: [{ name: 'Java', evidence: ['pom.xml'] }],
        },
        analyzedFiles: ['pom.xml'],
        chunks: 1,
        context: {
          included: [{ path: 'pom.xml', bytes: 1200, redactions: 0 }],
          excluded: [{ path: '.env.local', reason: 'SENSITIVE_FILE' }],
          bytes: 1200,
          truncated: false,
          redactions: 2,
        },
      },
      failure: null,
      createdAt: '2026-12-24T11:00:00Z',
      startedAt: '2026-12-24T11:00:02Z',
      finishedAt: '2026-12-24T11:01:00Z',
    };

    const runningRun: ProjectAnalysis = {
      id: 'an-active-2',
      projectId: project.id,
      model: 'qwen3:8b',
      state: 'RUNNING',
      progress: { stage: 'some_future_backend_stage', percent: 62 },
      report: null,
      failure: null,
      createdAt: '2026-12-24T12:00:00Z',
      startedAt: '2026-12-24T12:00:01Z',
      finishedAt: null,
    };

    let currentRuns: ProjectAnalysis[] = [completedRun];
    const startProjectAnalysis = vi.fn().mockImplementation(async () => {
      // Simulate another client having just started an analysis -> 409 INVALID_STATE
      currentRuns = [runningRun, completedRun];
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'INVALID_STATE',
        message: 'An analysis is already running.',
        retryable: false,
      });
    });

    const cancelProjectAnalysis = vi.fn().mockImplementation(async () => {
      const cancelled: ProjectAnalysis = { ...runningRun, state: 'CANCELLED', progress: null };
      currentRuns = [cancelled, completedRun];
      return { data: cancelled, source: 'live' as const };
    });

    const liveClient = createStubLiveClient({
      listProjects: vi.fn().mockResolvedValue({ data: [project], source: 'live' }),
      getProjectArchitecture: vi.fn().mockResolvedValue({ data: arch, source: 'live' }),
      listProjectAnalyses: vi
        .fn()
        .mockImplementation(async () => ({ data: currentRuns, source: 'live' })),
      getProjectAnalysis: vi.fn().mockImplementation(async (_pid, aid) => {
        const found = currentRuns.find((r) => r.id === aid) ?? completedRun;
        return { data: found, source: 'live' };
      }),
      startProjectAnalysis,
      cancelProjectAnalysis,
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });

    render(
      <AppProviders apiClient={liveClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/architecture']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    // Completed run's report.context privacy/redaction audit is visible
    expect(await within(main).findByText(/model context & privacy audit/i)).toBeInTheDocument();
    expect(within(main).getByText('2 redaction(s)')).toBeInTheDocument();
    expect(within(main).getByText('.env.local (SENSITIVE_FILE)')).toBeInTheDocument();

    // Starting when another run is active triggers 409 INVALID_STATE -> focuses active run
    await user.click(within(main).getByRole('button', { name: /run ai analysis/i }));
    expect(
      await within(main).findByText(/an ai analysis is already in progress/i),
    ).toBeInTheDocument();

    // Unknown progress.stage maps to plain "working" per OpenAPI 0.7.0-draft
    expect(await within(main).findByText(/stage: working \(62%\)/i)).toBeInTheDocument();

    // Cancel active analysis calls POST .../cancel
    await user.click(within(main).getByRole('button', { name: /cancel analysis/i }));
    await waitFor(() => {
      expect(cancelProjectAnalysis).toHaveBeenCalledWith(project.id, 'an-active-2');
    });
  });

  it('P2-03: synchronizes PENDING -> RUNNING -> SUCCEEDED without SSE, unlocks Run AI Analysis, preserves report:null in list cache, refreshes architecture map, and stops polling', async () => {
    const project = DEMO_OVERVIEW_SNAPSHOT.projects[0]!;
    const arch = DEMO_PROJECT_ARCHITECTURES[project.id]!;

    const baseRun: ProjectAnalysis = {
      id: 'an-poll-1',
      projectId: project.id,
      model: 'qwen3:8b',
      state: 'PENDING',
      progress: null,
      report: null,
      failure: null,
      createdAt: '2026-12-24T12:00:00Z',
      startedAt: null,
      finishedAt: null,
    };

    const succeededRun: ProjectAnalysis = {
      ...baseRun,
      state: 'SUCCEEDED',
      progress: null,
      startedAt: '2026-12-24T12:00:01Z',
      finishedAt: '2026-12-24T12:00:05Z',
      report: {
        id: 'rep-poll-1',
        projectId: project.id,
        operationId: 'op-poll-1',
        createdAt: '2026-12-24T12:00:05Z',
        model: 'qwen3:8b',
        promptVersion: '2',
        narrative: {
          summary: 'Freshly synced architecture report.',
          architecture: 'Polling reconciled without SSE.',
          components: [],
          observations: [],
        },
        facts: { languages: [], manifests: [], technologies: [] },
        analyzedFiles: ['pom.xml'],
        chunks: 1,
        context: {
          included: [{ path: 'pom.xml', bytes: 512, redactions: 0 }],
          excluded: [],
          bytes: 512,
          truncated: false,
          redactions: 0,
        },
      },
    };

    let pollCall = 0;
    let backendListState: ProjectAnalysis['state'] = 'PENDING';
    const getProjectArchitecture = vi.fn().mockResolvedValue({ data: arch, source: 'live' });
    const listProjectAnalyses = vi.fn().mockImplementation(async () => ({
      data: [{ ...baseRun, state: backendListState, report: null }],
      source: 'live' as const,
    }));
    const getProjectAnalysis = vi.fn().mockImplementation(async () => {
      pollCall += 1;
      if (pollCall === 1) {
        backendListState = 'RUNNING';
        return {
          data: {
            ...baseRun,
            state: 'RUNNING',
            progress: { stage: 'generating', percent: 55 },
            startedAt: '2026-12-24T12:00:01Z',
          },
          source: 'live' as const,
        };
      }
      backendListState = 'SUCCEEDED';
      return { data: succeededRun, source: 'live' as const };
    });

    const liveClient = createStubLiveClient({
      listProjects: vi.fn().mockResolvedValue({ data: [project], source: 'live' }),
      getProjectArchitecture,
      listProjectAnalyses,
      getProjectAnalysis,
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });

    render(
      <AppProviders apiClient={liveClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/architecture']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    // Initially active -> Run button is locked
    const runningBtn = await within(main).findByRole('button', { name: /analysis running/i });
    expect(runningBtn).toBeDisabled();

    // After 1.5s poll tick, transitions to SUCCEEDED without SSE -> button unlocks & report renders
    expect(
      await within(main).findByText('Freshly synced architecture report.', {}, { timeout: 4000 }),
    ).toBeInTheDocument();

    const runAgainBtn = await within(main).findByRole('button', { name: /run ai analysis/i });
    expect(runAgainBtn).toBeEnabled();

    // Architecture map refreshed after SUCCEEDED
    await waitFor(() => {
      expect(getProjectArchitecture.mock.calls.length).toBeGreaterThanOrEqual(2);
    });

    // Cached list preserves contractual `report: null` on list items
    const cachedList = queryClient.getQueryData<{ data: ProjectAnalysis[] }>([
      'project-analyses',
      project.id,
      'live',
      'http://127.0.0.1:8080',
    ]);
    expect(cachedList?.data[0]?.state).toBe('SUCCEEDED');
    expect(cachedList?.data[0]?.report).toBeNull();

    // Polling stops cleanly after terminal state (wait briefly and confirm no extra poll calls)
    const callsAtTerminal = getProjectAnalysis.mock.calls.length;
    await new Promise((resolve) => setTimeout(resolve, 1700));
    expect(getProjectAnalysis.mock.calls.length).toBe(callsAtTerminal);
  }, 10_000);

  it('P2-03: unlocks Run AI Analysis on RUNNING -> FAILED and RUNNING -> CANCELLED without SSE', async () => {
    const project = DEMO_OVERVIEW_SNAPSHOT.projects[0]!;
    const arch = DEMO_PROJECT_ARCHITECTURES[project.id]!;

    // Case 1: RUNNING -> FAILED without SSE
    const runFail: ProjectAnalysis = {
      id: 'an-fail-1',
      projectId: project.id,
      model: 'qwen3:8b',
      state: 'RUNNING',
      progress: { stage: 'generating', percent: 40 },
      report: null,
      failure: null,
      createdAt: '2026-12-24T12:00:00Z',
      startedAt: '2026-12-24T12:00:01Z',
      finishedAt: null,
    };

    let failCalls = 0;
    const liveFailClient = createStubLiveClient({
      listProjects: vi.fn().mockResolvedValue({ data: [project], source: 'live' }),
      getProjectArchitecture: vi.fn().mockResolvedValue({ data: arch, source: 'live' }),
      // Simulate stale list endpoint that hasn't been invalidated yet on first load
      listProjectAnalyses: vi.fn().mockImplementation(async () => ({
        data: [failCalls >= 2 ? { ...runFail, state: 'FAILED' as const, progress: null } : runFail],
        source: 'live' as const,
      })),
      getProjectAnalysis: vi.fn().mockImplementation(async () => {
        failCalls += 1;
        if (failCalls === 1) {
          return { data: runFail, source: 'live' as const };
        }
        return {
          data: {
            ...runFail,
            state: 'FAILED' as const,
            progress: null,
            failure: { code: 'PROVIDER_UNAVAILABLE', message: 'Local Ollama stopped responding.' },
            finishedAt: '2026-12-24T12:00:04Z',
          },
          source: 'live' as const,
        };
      }),
    });

    const qc1 = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const first = render(
      <AppProviders apiClient={liveFailClient} queryClient={qc1} enableRealtime={false}>
        <MemoryRouter initialEntries={['/architecture']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const main1 = screen.getByRole('main');
    expect(
      await within(main1).findByText(/analysis failed \(provider_unavailable\)/i, {}, { timeout: 4000 }),
    ).toBeInTheDocument();
    expect(await within(main1).findByRole('button', { name: /run ai analysis/i })).toBeEnabled();
    first.unmount();

    // Case 2: RUNNING -> CANCELLED without SSE
    const runCancel: ProjectAnalysis = {
      ...runFail,
      id: 'an-cancel-1',
    };
    let cancelCalls = 0;
    const liveCancelClient = createStubLiveClient({
      listProjects: vi.fn().mockResolvedValue({ data: [project], source: 'live' }),
      getProjectArchitecture: vi.fn().mockResolvedValue({ data: arch, source: 'live' }),
      listProjectAnalyses: vi.fn().mockImplementation(async () => ({
        data: [
          cancelCalls >= 2 ? { ...runCancel, state: 'CANCELLED' as const, progress: null } : runCancel,
        ],
        source: 'live' as const,
      })),
      getProjectAnalysis: vi.fn().mockImplementation(async () => {
        cancelCalls += 1;
        if (cancelCalls === 1) {
          return { data: runCancel, source: 'live' as const };
        }
        return {
          data: {
            ...runCancel,
            state: 'CANCELLED' as const,
            progress: null,
            finishedAt: '2026-12-24T12:00:04Z',
          },
          source: 'live' as const,
        };
      }),
    });

    const qc2 = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <AppProviders apiClient={liveCancelClient} queryClient={qc2} enableRealtime={false}>
        <MemoryRouter initialEntries={['/architecture']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const main2 = screen.getByRole('main');
    expect(
      await within(main2).findByText(/this analysis was cancelled before completion/i, {}, { timeout: 4000 }),
    ).toBeInTheDocument();
    expect(await within(main2).findByRole('button', { name: /run ai analysis/i })).toBeEnabled();
  }, 10_000);

  it('P2-03: keeps tracking active analysis in background when user selects a historical run, and isolates project switches', async () => {
    const user = userEvent.setup();
    const projectA = DEMO_OVERVIEW_SNAPSHOT.projects[0]!;
    const projectB = DEMO_OVERVIEW_SNAPSHOT.projects[1]!;
    const archA = DEMO_PROJECT_ARCHITECTURES[projectA.id]!;

    const historicalRun: ProjectAnalysis = {
      id: 'an-hist-1',
      projectId: projectA.id,
      model: 'qwen3:8b',
      state: 'SUCCEEDED',
      progress: null,
      report: {
        id: 'rep-hist-1',
        projectId: projectA.id,
        operationId: 'op-hist-1',
        createdAt: '2026-12-23T10:00:00Z',
        model: 'qwen3:8b',
        promptVersion: '2',
        narrative: {
          summary: 'Historical baseline report.',
          architecture: 'Baseline architecture.',
          components: [],
          observations: [],
        },
        facts: { languages: [], manifests: [], technologies: [] },
        analyzedFiles: ['README.md'],
        chunks: 1,
        context: {
          included: [{ path: 'README.md', bytes: 300, redactions: 0 }],
          excluded: [],
          bytes: 300,
          truncated: false,
          redactions: 0,
        },
      },
      failure: null,
      createdAt: '2026-12-23T09:59:00Z',
      startedAt: '2026-12-23T09:59:01Z',
      finishedAt: '2026-12-23T10:00:00Z',
    };

    const activeRun: ProjectAnalysis = {
      id: 'an-bg-2',
      projectId: projectA.id,
      model: 'llama3.2:latest',
      state: 'RUNNING',
      progress: { stage: 'summarizing', percent: 50 },
      report: null,
      failure: null,
      createdAt: '2026-12-24T12:00:00Z',
      startedAt: '2026-12-24T12:00:01Z',
      finishedAt: null,
    };

    let activeFinished = false;
    const liveClient = createStubLiveClient({
      listProjects: vi.fn().mockResolvedValue({ data: [projectA, projectB], source: 'live' }),
      getProjectArchitecture: vi.fn().mockImplementation(async (pid) => ({
        data: pid === projectA.id ? archA : { ...archA, projectId: pid, components: [], relationships: [], modules: [] },
        source: 'live' as const,
      })),
      listProjectAnalyses: vi.fn().mockImplementation(async (pid) => {
        if (pid === projectB.id) {
          return { data: [], source: 'live' as const };
        }
        return {
          data: [
            activeFinished ? { ...activeRun, state: 'SUCCEEDED' as const, progress: null } : activeRun,
            { ...historicalRun, report: null },
          ],
          source: 'live' as const,
        };
      }),
      getProjectAnalysis: vi.fn().mockImplementation(async (pid, aid) => {
        if (pid === projectA.id && aid === historicalRun.id) {
          return { data: historicalRun, source: 'live' as const };
        }
        if (!activeFinished) {
          return { data: activeRun, source: 'live' as const };
        }
        return {
          data: {
            ...activeRun,
            state: 'SUCCEEDED' as const,
            progress: null,
            finishedAt: '2026-12-24T12:01:00Z',
            report: { ...historicalRun.report!, id: 'rep-bg-2', narrative: { ...historicalRun.report!.narrative, summary: 'Background run done.' } },
          },
          source: 'live' as const,
        };
      }),
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    render(
      <AppProviders apiClient={liveClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/architecture']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    // Select historical completed run while an-bg-2 is RUNNING
    const runsList = await within(main).findByRole('list', { name: /project ai analysis runs/i });
    const runButtons = within(runsList).getAllByRole('button');
    expect(runButtons).toHaveLength(2);
    await user.click(runButtons[1]!);

    // Historical report is displayed while Run AI Analysis stays locked for the active run
    expect(await within(main).findByText('Historical baseline report.')).toBeInTheDocument();
    expect(within(main).getByRole('button', { name: /analysis running/i })).toBeDisabled();

    // Now the backend completes an-bg-2 -> background polling detects SUCCEEDED & unlocks button
    activeFinished = true;
    expect(
      await within(main).findByRole('button', { name: /run ai analysis/i }, { timeout: 4000 }),
    ).toBeEnabled();
    expect(within(main).getByText('Historical baseline report.')).toBeInTheDocument();

    // Switching to Project B isolates state cleanly (no runs from Project A shown)
    await user.selectOptions(
      within(main).getByLabelText('Select project for architecture'),
      projectB.id,
    );
    expect(await within(main).findByText(/no ai analyses recorded yet/i)).toBeInTheDocument();
    expect(within(main).queryByText('Historical baseline report.')).not.toBeInTheDocument();
  }, 10_000);
});
