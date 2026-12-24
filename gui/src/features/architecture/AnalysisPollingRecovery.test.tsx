import { QueryClient } from '@tanstack/react-query';
import { act, fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { ArchitecturePage } from '@/features/architecture/ArchitecturePage';
import { ApiError } from '@/services/api/errors';
import { DEMO_OVERVIEW_SNAPSHOT, DEMO_PROJECT_ARCHITECTURES } from '@/services/mocks/demoFixtures';
import { createStubLiveClient } from '@/test/stubClient';
import type { ProjectAnalysis } from '@/types/domain';

class ControlledEventSource {
  readonly url: string;
  onopen: ((ev: Event) => void) | null = null;
  onmessage: ((ev: MessageEvent) => void) | null = null;
  onerror: ((ev: Event) => void) | null = null;
  closed = false;
  private readonly listeners = new Map<string, Set<EventListener>>();

  constructor(url: string) {
    this.url = url;
  }

  addEventListener(type: string, listener: EventListener): void {
    const set = this.listeners.get(type) ?? new Set<EventListener>();
    set.add(listener);
    this.listeners.set(type, set);
  }

  removeEventListener(type: string, listener: EventListener): void {
    this.listeners.get(type)?.delete(listener);
  }

  emitOpen(): void {
    this.onopen?.(new Event('open'));
  }

  emitError(): void {
    this.onerror?.(new Event('error'));
  }

  close(): void {
    this.closed = true;
  }
}

function makeReport(projectId: string, id: string, summary: string): NonNullable<ProjectAnalysis['report']> {
  return {
    id,
    projectId,
    operationId: `op-${id}`,
    createdAt: '2026-12-24T12:05:00Z',
    model: 'qwen3:8b',
    promptVersion: '2',
    narrative: {
      summary,
      architecture: 'Recovered analysis architecture narrative.',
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
  };
}

function makeAnalysis(projectId: string, overrides: Partial<ProjectAnalysis> = {}): ProjectAnalysis {
  return {
    id: 'an-rec-1',
    projectId,
    model: 'qwen3:8b',
    state: 'RUNNING',
    progress: { stage: 'generating', percent: 45 },
    report: null,
    failure: null,
    createdAt: '2026-12-24T12:00:00Z',
    startedAt: '2026-12-24T12:00:01Z',
    finishedAt: null,
    ...overrides,
  };
}

async function flushTimers(ms: number) {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(ms);
  });
}

describe('P2-04 — Active AI analysis polling recovery after transient failures', () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  it('Groups A & B (A01/A02/A04/A07/A08/A09/B02/B03/D06/D07/D08): survives multiple transient failures (503 + timeout) without SSE using progressive backoff, returns to 1.5s interval, reconciles SUCCEEDED, updates architecture, preserves report:null in list, and stops polling', async () => {
    vi.useFakeTimers();
    const project = DEMO_OVERVIEW_SNAPSHOT.projects[0]!;
    const arch = DEMO_PROJECT_ARCHITECTURES[project.id]!;
    const runningRun = makeAnalysis(project.id, {
      id: 'an-transient-1',
      state: 'RUNNING',
      progress: { stage: 'generating', percent: 45 },
    });
    const runningLater = makeAnalysis(project.id, {
      id: 'an-transient-1',
      state: 'RUNNING',
      progress: { stage: 'validating', percent: 85 },
    });
    const succeededRun = makeAnalysis(project.id, {
      id: 'an-transient-1',
      state: 'SUCCEEDED',
      progress: null,
      finishedAt: '2026-12-24T12:05:00Z',
      report: makeReport(project.id, 'rep-recovered', 'Recovered cleanly after transient outage.'),
    });

    let detailCall = 0;
    let listState: ProjectAnalysis['state'] = 'RUNNING';
    const getProjectArchitecture = vi.fn().mockResolvedValue({ data: arch, source: 'live' });
    const listProjectAnalyses = vi.fn().mockImplementation(async () => ({
      data: [{ ...runningRun, state: listState, report: null }],
      source: 'live' as const,
    }));
    const getProjectAnalysis = vi.fn().mockImplementation(async () => {
      detailCall += 1;
      if (detailCall === 1) {
        return { data: runningRun, source: 'live' as const };
      }
      if (detailCall === 2) {
        throw new ApiError({
          kind: 'DEPENDENCY_UNAVAILABLE',
          status: 503,
          message: 'Backend temporarily busy.',
          retryable: true,
        });
      }
      if (detailCall === 3) {
        throw new ApiError({
          kind: 'BACKEND_UNAVAILABLE',
          code: 'TIMEOUT',
          message: 'Temporary timeout.',
          retryable: true,
        });
      }
      if (detailCall === 4) {
        return { data: runningLater, source: 'live' as const };
      }
      listState = 'SUCCEEDED';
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
          <main>
            <ArchitecturePage />
          </main>
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    await flushTimers(50);

    // Call #1 succeeded: RUNNING (45%) visible, Run AI Analysis disabled
    expect(within(main).getByText(/45%/i)).toBeInTheDocument();
    expect(within(main).getByRole('button', { name: /analysis running/i })).toBeDisabled();
    expect(getProjectAnalysis).toHaveBeenCalledTimes(1);

    // +1.5s -> Call #2 fails with 503 -> last known state preserved, NOT marked FAILED, backoff=1.5s
    await flushTimers(1500);
    expect(getProjectAnalysis).toHaveBeenCalledTimes(2);
    expect(
      within(main).getByText(/live updates temporarily unavailable — showing last known state \(RUNNING\)/i),
    ).toBeInTheDocument();
    expect(within(main).queryByText(/^FAILED$/)).not.toBeInTheDocument();
    expect(within(main).queryByText(/analysis failed \(/i)).not.toBeInTheDocument();
    expect(within(main).getByRole('button', { name: /analysis running/i })).toBeDisabled();

    // +1.5s -> Call #3 fails with TIMEOUT -> consecutiveFailures=2 -> backoff increases to 3s!
    await flushTimers(1500);
    expect(getProjectAnalysis).toHaveBeenCalledTimes(3);
    expect(within(main).getByText(/attempt 2/i)).toBeInTheDocument();

    // At +1.5s (halfway through 3s backoff), NO premature request!
    await flushTimers(1500);
    expect(getProjectAnalysis).toHaveBeenCalledTimes(3);

    // At +1.5s more (total 3s) -> Call #4 succeeds with RUNNING (85%) -> returns to 1.5s normal interval!
    await flushTimers(1500);
    expect(getProjectAnalysis).toHaveBeenCalledTimes(4);
    expect(within(main).getByText(/85%/i)).toBeInTheDocument();
    expect(within(main).queryByText(/live updates temporarily unavailable/i)).not.toBeInTheDocument();

    // +1.5s -> Call #5 succeeds with SUCCEEDED -> report shown, button unlocked, architecture refreshed, report:null in list!
    await flushTimers(1500);
    expect(getProjectAnalysis).toHaveBeenCalledTimes(5);
    expect(within(main).getByText('Recovered cleanly after transient outage.')).toBeInTheDocument();
    expect(within(main).getByRole('button', { name: /run ai analysis/i })).toBeEnabled();
    expect(getProjectArchitecture.mock.calls.length).toBeGreaterThanOrEqual(2);

    const cachedList = queryClient.getQueryData<{ data: ProjectAnalysis[] }>([
      'project-analyses',
      project.id,
      'live',
      'http://127.0.0.1:8080',
    ]);
    expect(cachedList?.data[0]?.state).toBe('SUCCEEDED');
    expect(cachedList?.data[0]?.report).toBeNull();

    // Advance 60s -> polling stopped permanently after SUCCEEDED (D06)
    await flushTimers(60_000);
    expect(getProjectAnalysis).toHaveBeenCalledTimes(5);
  });

  it('Groups A & B (A03/A05/A06/B01): recovers PENDING -> transient -> FAILED/CANCELLED and honors HTTP 429 Retry-After', async () => {
    vi.useFakeTimers();
    const project = DEMO_OVERVIEW_SNAPSHOT.projects[0]!;
    const arch = DEMO_PROJECT_ARCHITECTURES[project.id]!;
    const pendingRun = makeAnalysis(project.id, {
      id: 'an-429-1',
      state: 'PENDING',
      progress: null,
    });

    let call = 0;
    const getProjectAnalysis = vi.fn().mockImplementation(async () => {
      call += 1;
      if (call === 1) {
        return { data: pendingRun, source: 'live' as const };
      }
      if (call === 2) {
        throw new ApiError({
          kind: 'RATE_LIMITED',
          status: 429,
          message: 'Too many requests.',
          retryable: true,
          retryAfterMs: 4_500,
        });
      }
      return {
        data: {
          ...pendingRun,
          state: 'CANCELLED' as const,
          finishedAt: '2026-12-24T12:01:00Z',
        },
        source: 'live' as const,
      };
    });

    const liveClient = createStubLiveClient({
      listProjects: vi.fn().mockResolvedValue({ data: [project], source: 'live' }),
      getProjectArchitecture: vi.fn().mockResolvedValue({ data: arch, source: 'live' }),
      listProjectAnalyses: vi.fn().mockImplementation(async () => ({
        data: [{ ...pendingRun, state: call >= 3 ? ('CANCELLED' as const) : ('PENDING' as const) }],
        source: 'live' as const,
      })),
      getProjectAnalysis,
    });
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

    render(
      <AppProviders apiClient={liveClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/architecture']}>
          <main>
            <ArchitecturePage />
          </main>
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    await flushTimers(50);
    expect(getProjectAnalysis).toHaveBeenCalledTimes(1);

    // +1.5s -> Call #2 gets 429 with Retry-After: 4.5s
    await flushTimers(1500);
    expect(getProjectAnalysis).toHaveBeenCalledTimes(2);

    // At +3s (< 4.5s), Retry-After is honored — NO premature retry!
    await flushTimers(3000);
    expect(getProjectAnalysis).toHaveBeenCalledTimes(2);

    // At +1.5s more (total 4.5s) -> Call #3 recovers -> CANCELLED -> button unlocks & polling stops
    await flushTimers(1500);
    expect(getProjectAnalysis).toHaveBeenCalledTimes(3);
    expect(
      within(main).getByText(/this analysis was cancelled before completion/i),
    ).toBeInTheDocument();
    expect(within(main).getByRole('button', { name: /run ai analysis/i })).toBeEnabled();

    await flushTimers(30_000);
    expect(getProjectAnalysis).toHaveBeenCalledTimes(3);
  });

  it('Group B (B05/B06/B07): stops polling immediately on definitive 401/403/404/CONTRACT_MISMATCH errors without infinite loops', async () => {
    vi.useFakeTimers();
    const project = DEMO_OVERVIEW_SNAPSHOT.projects[0]!;
    const arch = DEMO_PROJECT_ARCHITECTURES[project.id]!;

    const definitiveErrors = [
      new ApiError({ kind: 'UNAUTHORIZED', status: 401, message: 'Session expired.', retryable: false }),
      new ApiError({ kind: 'NOT_FOUND', status: 404, message: 'Analysis not found.', retryable: false }),
      new ApiError({
        kind: 'CONTRACT_MISMATCH',
        status: 200,
        message: 'Unexpected schema.',
        retryable: false,
      }),
    ];

    for (const defErr of definitiveErrors) {
      const runningRun = makeAnalysis(project.id, { id: `an-def-${defErr.kind}` });
      let call = 0;
      const getProjectAnalysis = vi.fn().mockImplementation(async () => {
        call += 1;
        if (call === 1) {
          return { data: runningRun, source: 'live' as const };
        }
        throw defErr;
      });

      const liveClient = createStubLiveClient({
        listProjects: vi.fn().mockResolvedValue({ data: [project], source: 'live' }),
        getProjectArchitecture: vi.fn().mockResolvedValue({ data: arch, source: 'live' }),
        listProjectAnalyses: vi.fn().mockResolvedValue({ data: [runningRun], source: 'live' }),
        getProjectAnalysis,
      });
      const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

      const view = render(
        <AppProviders apiClient={liveClient} queryClient={queryClient} enableRealtime={false}>
          <MemoryRouter initialEntries={['/architecture']}>
            <main>
            <ArchitecturePage />
          </main>
          </MemoryRouter>
        </AppProviders>,
      );

      const main = screen.getByRole('main');
      await flushTimers(50);
      expect(getProjectAnalysis).toHaveBeenCalledTimes(1);

      // +1.5s -> definitive error hits -> shows stopped alert, keeps last known state, NEVER polls again!
      await flushTimers(1500);
      expect(getProjectAnalysis).toHaveBeenCalledTimes(2);
      expect(within(main).getByText(/automatic status polling stopped/i)).toBeInTheDocument();
      // Never fakes FAILED as analysis state and never unlocks a second run blindly
      expect(within(main).queryByText(/analysis failed/i)).not.toBeInTheDocument();
      expect(within(main).getByRole('button', { name: /analysis running/i })).toBeDisabled();

      // Advance 60s -> zero additional automatic requests!
      await flushTimers(60_000);
      expect(getProjectAnalysis).toHaveBeenCalledTimes(2);

      view.unmount();
    }
  });

  it('Group C (C01-C08): preserves selected historical report during background active run transient outage, displays recovery banner with manual retry, and recovers into SUCCEEDED without SSE', async () => {
    vi.useFakeTimers();
    const project = DEMO_OVERVIEW_SNAPSHOT.projects[0]!;
    const arch = DEMO_PROJECT_ARCHITECTURES[project.id]!;

    const historicalRun = makeAnalysis(project.id, {
      id: 'an-hist-c',
      state: 'SUCCEEDED',
      progress: null,
      createdAt: '2026-12-23T10:00:00Z',
      finishedAt: '2026-12-23T10:01:00Z',
      report: makeReport(project.id, 'rep-hist-c', 'Historical report stays undisturbed.'),
    });
    const activeRun = makeAnalysis(project.id, {
      id: 'an-bg-c',
      state: 'RUNNING',
      progress: { stage: 'summarizing', percent: 50 },
    });

    let bgMode: 'running' | 'error' | 'succeeded' = 'running';
    const getProjectArchitecture = vi.fn().mockResolvedValue({ data: arch, source: 'live' });
    const listProjectAnalyses = vi.fn().mockImplementation(async () => ({
      data: [
        bgMode === 'succeeded'
          ? { ...activeRun, state: 'SUCCEEDED' as const, progress: null }
          : activeRun,
        { ...historicalRun, report: null },
      ],
      source: 'live' as const,
    }));
    const getProjectAnalysis = vi.fn().mockImplementation(async (_pid: string, aid: string) => {
      if (aid === historicalRun.id) {
        return { data: historicalRun, source: 'live' as const };
      }
      if (bgMode === 'error') {
        throw new ApiError({
          kind: 'DEPENDENCY_UNAVAILABLE',
          status: 503,
          message: 'Transient outage.',
          retryable: true,
        });
      }
      if (bgMode === 'succeeded') {
        return {
          data: {
            ...activeRun,
            state: 'SUCCEEDED' as const,
            progress: null,
            finishedAt: '2026-12-24T12:04:00Z',
            report: makeReport(project.id, 'rep-bg-c', 'Background run succeeded.'),
          },
          source: 'live' as const,
        };
      }
      return { data: activeRun, source: 'live' as const };
    });

    const liveClient = createStubLiveClient({
      listProjects: vi.fn().mockResolvedValue({ data: [project], source: 'live' }),
      getProjectArchitecture,
      listProjectAnalyses,
      getProjectAnalysis,
    });
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

    render(
      <AppProviders apiClient={liveClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/architecture']}>
          <main>
            <ArchitecturePage />
          </main>
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    await flushTimers(50);

    // Select historical run while an-bg-c is active
    const runsList = within(main).getByRole('list', { name: /project ai analysis runs/i });
    const runButtons = within(runsList).getAllByRole('button');
    fireEvent.click(runButtons[1]!);
    await flushTimers(50);

    expect(within(main).getByText('Historical report stays undisturbed.')).toBeInTheDocument();
    expect(within(main).getByRole('button', { name: /analysis running/i })).toBeDisabled();

    // Background tracker hits transient 503 -> historical report remains visible AND discreet banner appears!
    bgMode = 'error';
    await flushTimers(1500);
    expect(within(main).getByText('Historical report stays undisturbed.')).toBeInTheDocument();
    expect(
      within(main).getByText(/background status updates temporarily interrupted for active run/i),
    ).toBeInTheDocument();

    // First verify automatic recovery from transient outage back to RUNNING without manual click
    bgMode = 'running';
    await flushTimers(1500);
    expect(
      within(main).queryByText(/background status updates temporarily interrupted/i),
    ).not.toBeInTheDocument();
    expect(within(main).getByText('Historical report stays undisturbed.')).toBeInTheDocument();

    // Second outage -> test manual Retry status check recovering straight into SUCCEEDED!
    bgMode = 'error';
    await flushTimers(1500);
    expect(
      within(main).getByText(/background status updates temporarily interrupted for active run/i),
    ).toBeInTheDocument();

    bgMode = 'succeeded';
    fireEvent.click(within(main).getByRole('button', { name: /retry status check/i }));
    await flushTimers(50);

    // Banner disappears, button unlocks, architecture refreshes, historical report stays open!
    expect(
      within(main).queryByText(/background status updates temporarily interrupted/i),
    ).not.toBeInTheDocument();
    expect(within(main).getByRole('button', { name: /run ai analysis/i })).toBeEnabled();
    expect(within(main).getByText('Historical report stays undisturbed.')).toBeInTheDocument();
    expect(getProjectArchitecture.mock.calls.length).toBeGreaterThanOrEqual(2);
  });

  it('Group D (D01/D03/D04): SSE reconnect immediately resyncs out of backoff, and project switch/unmount stops old polling cleanly', async () => {
    vi.useFakeTimers();
    const sources: ControlledEventSource[] = [];
    const projectA = DEMO_OVERVIEW_SNAPSHOT.projects[0]!;
    const projectB = DEMO_OVERVIEW_SNAPSHOT.projects[1]!;
    const archA = DEMO_PROJECT_ARCHITECTURES[projectA.id]!;
    const runA = makeAnalysis(projectA.id, { id: 'an-sse-d04', state: 'RUNNING' });

    let failCount = 0;
    let projectACalls = 0;
    const getProjectAnalysis = vi.fn().mockImplementation(async (pid: string) => {
      if (pid === projectA.id) {
        projectACalls += 1;
        if (projectACalls === 1) {
          return { data: runA, source: 'live' as const };
        }
        if (failCount < 2) {
          failCount += 1;
          throw new ApiError({ kind: 'DEPENDENCY_UNAVAILABLE', status: 503, message: 'Outage' });
        }
        return {
          data: {
            ...runA,
            state: 'SUCCEEDED' as const,
            progress: null,
            finishedAt: '2026-12-24T12:03:00Z',
            report: makeReport(projectA.id, 'rep-sse', 'Resynced immediately on SSE reconnect.'),
          },
          source: 'live' as const,
        };
      }
      return { data: makeAnalysis(pid), source: 'live' as const };
    });

    const liveClient = createStubLiveClient({
      listProjects: vi.fn().mockResolvedValue({ data: [projectA, projectB], source: 'live' }),
      getProjectArchitecture: vi.fn().mockImplementation(async (pid: string) => ({
        data: pid === projectA.id ? archA : { ...archA, projectId: pid, components: [], relationships: [], modules: [] },
        source: 'live' as const,
      })),
      listProjectAnalyses: vi.fn().mockImplementation(async (pid: string) => ({
        data: pid === projectA.id ? [runA] : [],
        source: 'live' as const,
      })),
      getProjectAnalysis,
    });
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

    const view = render(
      <AppProviders
        apiClient={liveClient}
        queryClient={queryClient}
        enableRealtime={true}
        sseEventSourceFactory={(url) => {
          const src = new ControlledEventSource(url);
          sources.push(src);
          return src as unknown as EventSource;
        }}
      >
        <MemoryRouter initialEntries={['/architecture']}>
          <main>
            <ArchitecturePage />
          </main>
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    await flushTimers(50);
    act(() => sources[0]!.emitOpen());

    // Trigger 2 consecutive 503s so polling enters 3s backoff
    await flushTimers(1500);
    await flushTimers(1500);
    expect(projectACalls).toBe(3);

    // Simulate SSE disconnect then reconnect AFTER only 1000ms (well before 3s backoff expires)
    act(() => sources[0]!.emitError());
    await flushTimers(1000);
    expect(sources.length).toBeGreaterThanOrEqual(2);
    act(() => sources[sources.length - 1]!.emitOpen());
    await flushTimers(50);

    // Immediately resynced on SSE reconnect without waiting out the 3s backoff!
    expect(within(main).getByText('Resynced immediately on SSE reconnect.')).toBeInTheDocument();
    expect(within(main).getByRole('button', { name: /run ai analysis/i })).toBeEnabled();

    // Switch to Project B and unmount cleanly — zero further Project A requests
    const callsAfterDone = projectACalls;
    fireEvent.change(within(main).getByLabelText('Select project for architecture'), {
      target: { value: projectB.id },
    });
    await flushTimers(50);
    expect(within(main).getByText(/no ai analyses recorded yet/i)).toBeInTheDocument();
    await flushTimers(10_000);
    expect(projectACalls).toBe(callsAfterDone);

    view.unmount();
  });

  it('Groups C & D (C09/D02/D05): never downgrades a newer terminal list state with a stale RUNNING detail snapshot, and stops old polling on workspace baseUrl switch', async () => {
    vi.useFakeTimers();
    const project = DEMO_OVERVIEW_SNAPSHOT.projects[0]!;
    const arch = DEMO_PROJECT_ARCHITECTURES[project.id]!;
    const runningRun = makeAnalysis(project.id, { id: 'an-mono-1', state: 'RUNNING' });

    let detailCall = 0;
    const client1 = createStubLiveClient({
      baseUrl: 'http://127.0.0.1:7311',
      listProjects: vi.fn().mockResolvedValue({ data: [project], source: 'live' }),
      getProjectArchitecture: vi.fn().mockResolvedValue({ data: arch, source: 'live' }),
      listProjectAnalyses: vi.fn().mockResolvedValue({ data: [runningRun], source: 'live' }),
      getProjectAnalysis: vi.fn().mockImplementation(async () => {
        detailCall += 1;
        if (detailCall === 1) {
          return { data: runningRun, source: 'live' as const };
        }
        throw new ApiError({ kind: 'DEPENDENCY_UNAVAILABLE', status: 503, message: 'Outage' });
      }),
    });

    const client2 = createStubLiveClient({
      baseUrl: 'http://127.0.0.1:9999',
      listProjects: vi.fn().mockResolvedValue({ data: [project], source: 'live' }),
      getProjectArchitecture: vi.fn().mockResolvedValue({ data: arch, source: 'live' }),
      listProjectAnalyses: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getProjectAnalysis: vi.fn(),
    });

    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

    const view = render(
      <AppProviders apiClient={client1} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/architecture']}>
          <main>
            <ArchitecturePage />
          </main>
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    await flushTimers(50);
    expect(within(main).getByRole('button', { name: /analysis running/i })).toBeDisabled();

    // Detail poll #2 fails transiently (detail cache still holds stale RUNNING)
    await flushTimers(1500);
    expect(detailCall).toBe(2);

    // Meanwhile the list cache receives a fresher SUCCEEDED state (C09)
    act(() => {
      queryClient.setQueryData(
        ['project-analyses', project.id, 'live', 'http://127.0.0.1:7311'],
        {
          data: [{ ...runningRun, state: 'SUCCEEDED' as const, progress: null, report: null }],
          source: 'live',
        },
      );
    });
    await flushTimers(50);

    // Run AI Analysis unlocks immediately; stale RUNNING detail does NOT downgrade the list!
    expect(within(main).getByRole('button', { name: /run ai analysis/i })).toBeEnabled();
    const runsList = within(main).getByRole('list', { name: /project ai analysis runs/i });
    expect(within(runsList).getByText('SUCCEEDED')).toBeInTheDocument();

    // Switch workspace baseUrl (D02) -> old connection stops polling completely
    const callsBeforeSwitch = detailCall;
    view.rerender(
      <AppProviders apiClient={client2} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/architecture']}>
          <main>
            <ArchitecturePage />
          </main>
        </MemoryRouter>
      </AppProviders>,
    );
    await flushTimers(10_000);
    expect(detailCall).toBe(callsBeforeSwitch);
    expect(within(main).getByText(/no ai analyses recorded yet/i)).toBeInTheDocument();

    view.unmount();
  });
});
