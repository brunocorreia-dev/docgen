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
});
