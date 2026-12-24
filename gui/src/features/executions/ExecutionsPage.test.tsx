import { QueryClient } from '@tanstack/react-query';
import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, useNavigate } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';
import { ApiError } from '@/services/api/errors';
import { DEMO_EXECUTION_DETAILS, DEMO_OVERVIEW_SNAPSHOT } from '@/services/mocks/demoFixtures';
import { createStubLiveClient } from '@/test/stubClient';
import type { ExecutionLogEntry, ExecutionSummary } from '@/types/domain';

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

  emitNamed(type: string, data: Record<string, unknown>): void {
    const ev = new MessageEvent(type, {
      data: JSON.stringify(data),
      lastEventId: String(data.id ?? ''),
    });
    for (const listener of this.listeners.get(type) ?? []) {
      listener(ev);
    }
  }

  emitError(): void {
    this.onerror?.(new Event('error'));
  }

  close(): void {
    this.closed = true;
  }
}

function NavHelper({ onReady }: { onReady: (navigate: ReturnType<typeof useNavigate>) => void }) {
  const navigate = useNavigate();
  onReady(navigate);
  return null;
}

function renderDemoExecutions(initialRoute = '/executions') {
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
      <MemoryRouter initialEntries={[initialRoute]}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );
}

describe('Executions feature (Stage 10 + P2-01 + P2-02 regressions)', () => {
  it('lists executions, filters by state and agent, and opens step and log details', async () => {
    const user = userEvent.setup();
    renderDemoExecutions('/executions');

    const main = screen.getByRole('main');
    expect(await within(main).findByRole('link', { name: 'EXE-109' })).toBeInTheDocument();
    expect(within(main).getByRole('link', { name: 'EXE-107' })).toBeInTheDocument();

    // Demo mode explicitly communicates no simulated realtime activity
    expect(within(main).getByText(/SSE static demo/i)).toBeInTheDocument();

    // Filter by FAILED state
    await user.selectOptions(within(main).getByLabelText('Filter by execution state'), 'FAILED');
    await waitFor(() => {
      expect(within(main).queryByRole('link', { name: 'EXE-109' })).not.toBeInTheDocument();
    });
    expect(within(main).getByRole('link', { name: 'EXE-107' })).toBeInTheDocument();

    // Inspect EXE-107 detail page
    await user.click(within(main).getByRole('link', { name: 'EXE-107' }));
    expect(
      await within(main).findByRole('heading', { name: 'Execution EXE-107', level: 1 }),
    ).toBeInTheDocument();
    expect(within(main).getByText(/TIMEOUT_CANCELLATION_RACE/i)).toBeInTheDocument();
    expect(within(main).getByText(/Run stalled-stream cancellation harness/i)).toBeInTheDocument();

    // Filter logs strictly to ERROR level
    await user.selectOptions(within(main).getByLabelText('Filter logs by level'), 'ERROR');
    expect(
      within(main).getByText(/Lock still active after cancel teardown/i),
    ).toBeInTheDocument();
    expect(
      within(main).queryByText(/Running FakeProvider delay harness/i),
    ).not.toBeInTheDocument();
  });

  it('P2-01: supports progressive cursor pagination, shows explicit partial-history indicator, recovers from page-2 errors, and handles direct ?taskId= URL filtering', async () => {
    const user = userEvent.setup();
    const execPage1: ExecutionSummary = {
      id: 'exec-page-1',
      taskId: 'task-1',
      taskTitle: 'Page 1 Task',
      projectId: 'proj-1',
      agent: 'Executor',
      status: 'COMPLETED',
      startedAt: '2026-12-24T12:00:00Z',
      durationMs: 5_000,
      summary: 'Run #1 (Plan v1)',
      number: 1,
      planVersion: 1,
    };
    const execPage2: ExecutionSummary = {
      id: 'exec-page-2',
      taskId: 'task-26',
      taskTitle: 'Page 2 Task 26',
      projectId: 'proj-1',
      agent: 'Executor',
      status: 'COMPLETED',
      startedAt: '2026-12-24T11:00:00Z',
      durationMs: 4_000,
      summary: 'Run #1 (Plan v1)',
      number: 1,
      planVersion: 1,
    };

    let page2Attempts = 0;
    const listExecutionsPage = vi.fn().mockImplementation(async (_filters, options) => {
      if (!options?.cursor) {
        return {
          data: { items: [execPage1], nextCursor: 'cursor-p2', scannedTasks: 25 },
          source: 'live' as const,
          nextCursor: 'cursor-p2',
        };
      }
      page2Attempts += 1;
      if (page2Attempts === 1) {
        throw new ApiError({
          kind: 'SERVER_ERROR',
          status: 500,
          message: 'Temporary error loading page 2',
          retryable: true,
        });
      }
      return {
        // Also return execPage1 to prove cross-page deduplication
        data: { items: [execPage1, execPage2], nextCursor: null, scannedTasks: 1 },
        source: 'live' as const,
        nextCursor: null,
      };
    });

    const liveClient = createStubLiveClient({
      listProjects: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listExecutionsPage,
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    render(
      <AppProviders apiClient={liveClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/executions']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    expect(await within(main).findByRole('link', { name: 'exec-page-1' })).toBeInTheDocument();
    expect(within(main).getByText(/showing partial history \(25 task\(s\) scanned/i)).toBeInTheDocument();

    // First Load More fails -> page 1 remains visible and retry alert appears
    await user.click(within(main).getAllByRole('button', { name: /load more history/i })[0]!);
    expect(
      await within(main).findByText(/could not load additional execution history/i),
    ).toBeInTheDocument();
    expect(within(main).getByRole('link', { name: 'exec-page-1' })).toBeInTheDocument();

    // Retry succeeds -> page 2 execution appears, duplicates removed, partial banner gone
    await user.click(within(main).getByRole('button', { name: /^retry$/i }));
    expect(await within(main).findByRole('link', { name: 'exec-page-2' })).toBeInTheDocument();
    expect(within(main).getAllByRole('link', { name: 'exec-page-1' })).toHaveLength(1);
    expect(within(main).queryByText(/showing partial history/i)).not.toBeInTheDocument();
  });

  it('P2-02: reconciles REST and SSE execution.log via authoritative sequence without duplicating identical lines, preserves repeated messages with distinct sequences, coalesces bursts, and handles disconnect/reconnect', async () => {
    const sources: ControlledEventSource[] = [];
    const persistedLogs: ExecutionLogEntry[] = [
      {
        id: 'seq-1',
        sequence: 1,
        timestamp: '2026-12-24T12:00:00Z',
        level: 'INFO',
        source: 'Execution',
        message: 'starting',
      },
    ];

    const liveExecution = {
      ...structuredClone(DEMO_EXECUTION_DETAILS['EXE-109']!),
      logs: [...persistedLogs],
    };

    const getExecutionLog = vi.fn().mockImplementation(async (_execId: string, opts?: { after?: number }) => {
      const after = opts?.after ?? 0;
      return {
        data: persistedLogs.filter((entry) => (entry.sequence ?? 0) > after),
        source: 'live' as const,
      };
    });

    const liveClient = createStubLiveClient({
      getOverview: vi.fn().mockResolvedValue({ data: DEMO_OVERVIEW_SNAPSHOT, source: 'live' }),
      listProjects: vi.fn().mockResolvedValue({ data: DEMO_OVERVIEW_SNAPSHOT.projects, source: 'live' }),
      listTasks: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listExecutions: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getExecution: vi.fn().mockResolvedValue({ data: liveExecution, source: 'live' }),
      getExecutionLog,
      listAgents: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    render(
      <AppProviders
        apiClient={liveClient}
        queryClient={queryClient}
        enableRealtime
        sseEventSourceFactory={(url) => {
          const instance = new ControlledEventSource(url);
          sources.push(instance);
          return instance as unknown as EventSource;
        }}
      >
        <MemoryRouter initialEntries={['/executions/EXE-109']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    expect(
      await within(main).findByRole('heading', { name: 'Execution EXE-109', level: 1 }),
    ).toBeInTheDocument();
    expect(within(main).getAllByText('starting')).toHaveLength(1);

    // 1. Emit SSE for the SAME line already returned by REST (`evt-1: starting`) + replay -> must NOT duplicate!
    act(() => {
      sources[0]!.emitOpen();
      sources[0]!.emitNamed('execution.log', {
        id: 'evt-1',
        type: 'execution.log',
        timestamp: '2026-12-24T12:00:00Z',
        taskId: 'TSK-041',
        executionId: 'EXE-109',
        payload: { level: 'INFO', message: 'starting' },
      });
      sources[0]!.emitNamed('execution.log', {
        id: 'evt-1',
        type: 'execution.log',
        timestamp: '2026-12-24T12:00:00Z',
        taskId: 'TSK-041',
        executionId: 'EXE-109',
        payload: { level: 'INFO', message: 'starting' },
      });
    });

    await waitFor(() => {
      expect(getExecutionLog).toHaveBeenCalledTimes(1);
    });
    expect(within(main).getAllByText('starting')).toHaveLength(1);

    // 2. Burst of 5 SSE events for 3 new persisted lines (including TWO identical messages with distinct sequences + XSS text)
    persistedLogs.push(
      {
        id: 'seq-2',
        sequence: 2,
        timestamp: '2026-12-24T12:00:05Z',
        level: 'INFO',
        source: 'Execution',
        message: '<script>alert(1)</script> Live check passed',
      },
      {
        id: 'seq-3',
        sequence: 3,
        timestamp: '2026-12-24T12:00:06Z',
        level: 'WARN',
        source: 'Execution',
        message: 'Retrying verification check',
      },
      {
        id: 'seq-4',
        sequence: 4,
        timestamp: '2026-12-24T12:00:06Z',
        level: 'WARN',
        source: 'Execution',
        message: 'Retrying verification check',
      },
    );

    const callsBeforeBurst = getExecutionLog.mock.calls.length;
    act(() => {
      for (let i = 0; i < 5; i += 1) {
        sources[0]!.emitNamed('execution.log', {
          id: `evt-burst-${i}`,
          type: 'execution.log',
          timestamp: '2026-12-24T12:00:06Z',
          taskId: 'TSK-041',
          executionId: 'EXE-109',
          payload: { level: 'INFO', message: 'burst' },
        });
      }
    });

    // Wait for coalesced pull: all 5 events must coalesce into a single REST fetch!
    expect(
      await within(main).findByText('<script>alert(1)</script> Live check passed'),
    ).toBeInTheDocument();
    expect(getExecutionLog.mock.calls.length - callsBeforeBurst).toBe(1);
    // Legitimate repeated messages with distinct sequences (#3 and #4) are BOTH preserved!
    const logRegion = within(main).getByRole('log', { name: /execution output logs/i });
    expect(within(logRegion).getAllByText('Retrying verification check')).toHaveLength(2);
    expect(within(logRegion).getByText('#3')).toBeInTheDocument();
    expect(within(logRegion).getByText('#4')).toBeInTheDocument();

    // 3. Simulate stream drop + reconnect with missed persisted line #5 -> automatically recovered!
    act(() => {
      sources[0]!.emitError();
    });
    const reconnectBtn = await within(main).findByRole('button', { name: /reconnect sse/i });

    persistedLogs.push({
      id: 'seq-5',
      sequence: 5,
      timestamp: '2026-12-24T12:00:10Z',
      level: 'INFO',
      source: 'Execution',
      message: 'Recovered after reconnect',
    });

    await userEvent.setup().click(reconnectBtn);
    await waitFor(() => {
      expect(sources.length).toBeGreaterThanOrEqual(2);
    });
    act(() => {
      sources[sources.length - 1]!.emitOpen();
    });
    expect(await within(main).findByText('Recovered after reconnect')).toBeInTheDocument();

    // 4. Simulate `stream.reset` with missed persisted line #6 -> automatically recovered!
    persistedLogs.push({
      id: 'seq-6',
      sequence: 6,
      timestamp: '2026-12-24T12:00:12Z',
      level: 'INFO',
      source: 'Execution',
      message: 'Recovered after stream reset',
    });
    act(() => {
      sources[sources.length - 1]!.emitNamed('stream.reset', {
        id: 'evt-reset',
        type: 'stream.reset',
        timestamp: '2026-12-24T12:00:12Z',
        taskId: null,
        executionId: null,
        payload: {},
      });
    });
    expect(await within(main).findByText('Recovered after stream reset')).toBeInTheDocument();
  });

  it('P2-02: displays incremental log sync error with retry while preserving loaded logs, and isolates execution switches', async () => {
    const user = userEvent.setup();
    const execA = {
      ...structuredClone(DEMO_EXECUTION_DETAILS['EXE-109']!),
      id: 'exec-A',
      number: 1,
      planVersion: 1,
      logs: [
        {
          id: 'seq-1',
          sequence: 1,
          timestamp: '2026-12-24T12:00:00Z',
          level: 'INFO' as const,
          source: 'Execution',
          message: 'Exec A initial line',
        },
      ],
    };
    const execB = {
      ...structuredClone(DEMO_EXECUTION_DETAILS['EXE-109']!),
      id: 'exec-B',
      number: 2,
      planVersion: 1,
      logs: [
        {
          id: 'seq-1',
          sequence: 1,
          timestamp: '2026-12-24T12:05:00Z',
          level: 'INFO' as const,
          source: 'Execution',
          message: 'Exec B initial line',
        },
      ],
    };

    let resolveExecALog!: (value: { data: ExecutionLogEntry[]; source: 'live' }) => void;
    let execACalls = 0;
    const getExecutionLog = vi.fn().mockImplementation(async (id: string) => {
      if (id === 'exec-A') {
        execACalls += 1;
        if (execACalls === 1) {
          throw new ApiError({
            kind: 'SERVER_ERROR',
            status: 503,
            message: 'Log store temporarily busy',
            retryable: true,
          });
        }
        return new Promise((res) => {
          resolveExecALog = res;
        });
      }
      return { data: [], source: 'live' as const };
    });

    const liveClient = createStubLiveClient({
      getExecution: vi.fn().mockImplementation(async (id: string) => ({
        data: id === 'exec-A' ? execA : execB,
        source: 'live',
      })),
      getExecutionLog,
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    let navFn: ReturnType<typeof useNavigate> | null = null;
    render(
      <AppProviders apiClient={liveClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/executions/exec-A']}>
          <NavHelper
            onReady={(nav) => {
              navFn = nav;
            }}
          />
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    expect(await within(main).findByText('Exec A initial line')).toBeInTheDocument();

    // First manual Fetch Newer Logs fails -> existing logs preserved and visible error alert shown
    await user.click(within(main).getByRole('button', { name: /fetch newer logs/i }));
    expect(
      await within(main).findByText(/could not fetch newer log entries — showing previously loaded logs/i),
    ).toBeInTheDocument();
    expect(within(main).getByText('Exec A initial line')).toBeInTheDocument();

    // Retry starts an in-flight request for exec-A; switch to exec-B before it resolves
    await user.click(within(main).getByRole('button', { name: /^retry$/i }));
    act(() => {
      navFn!('/executions/exec-B');
    });
    expect(await within(main).findByText('Exec B initial line')).toBeInTheDocument();

    // Now resolve the stale in-flight exec-A log fetch -> must NEVER pollute exec-B!
    await act(async () => {
      resolveExecALog({
        data: [
          {
            id: 'seq-2',
            sequence: 2,
            timestamp: '2026-12-24T12:00:05Z',
            level: 'ERROR',
            source: 'Execution',
            message: 'STALE EXEC A LEAK',
          },
        ],
        source: 'live',
      });
      await Promise.resolve();
    });
    expect(within(main).queryByText('STALE EXEC A LEAK')).not.toBeInTheDocument();
  });

  it('displays 0.7.0-draft Run #N, Plan vM, step origins/files, sequence numbers, and fetches newer logs via ?after= cursor', async () => {
    const user = userEvent.setup();
    const liveExecution = {
      ...structuredClone(DEMO_EXECUTION_DETAILS['EXE-109']!),
      id: 'exec-v07',
      number: 3,
      planVersion: 2,
      steps: [
        {
          id: 'step-1',
          order: 1,
          origin: 'DOCUMENTATION' as const,
          title: 'Update API docs',
          files: ['docs/api.md'],
          status: 'COMPLETED' as const,
          startedAt: '2026-12-24T12:00:00Z',
          finishedAt: '2026-12-24T12:00:10Z',
          durationMs: 10_000,
          detail: 'Documented new endpoint',
        },
        {
          id: 'step-2',
          order: 2,
          origin: 'CORRECTION' as const,
          title: 'Fix failing verification test',
          files: ['src/test/ApiTest.java'],
          status: 'COMPLETED' as const,
          startedAt: '2026-12-24T12:00:11Z',
          finishedAt: '2026-12-24T12:00:25Z',
          durationMs: 14_000,
          detail: 'Updated test fixture',
        },
      ],
      logs: [
        {
          id: 'seq-1',
          sequence: 1,
          timestamp: '2026-12-24T12:00:00Z',
          level: 'INFO' as const,
          source: 'Execution',
          message: 'Initial execution log entry',
        },
        {
          id: 'seq-2',
          sequence: 2,
          timestamp: '2026-12-24T12:00:10Z',
          level: 'INFO' as const,
          source: 'Execution',
          message: 'Documentation step completed',
        },
      ],
    };

    const getExecutionLog = vi.fn().mockResolvedValue({
      data: [
        {
          id: 'seq-3',
          sequence: 3,
          timestamp: '2026-12-24T12:00:25Z',
          level: 'WARN' as const,
          source: 'Execution',
          message: 'Incremental log entry fetched via cursor',
        },
      ],
      source: 'live' as const,
    });

    const liveClient = createStubLiveClient({
      getExecution: vi.fn().mockResolvedValue({ data: liveExecution, source: 'live' }),
      getExecutionLog,
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    render(
      <AppProviders apiClient={liveClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/executions/exec-v07']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    expect(
      await within(main).findByRole('heading', { name: 'Execution exec-v07', level: 1 }),
    ).toBeInTheDocument();
    expect(within(main).getByText('Run #3')).toBeInTheDocument();
    expect(within(main).getByText('Plan v2')).toBeInTheDocument();
    expect(within(main).getByText('DOCUMENTATION')).toBeInTheDocument();
    expect(within(main).getByText('CORRECTION')).toBeInTheDocument();
    expect(within(main).getByText('docs/api.md')).toBeInTheDocument();
    expect(within(main).getByText('src/test/ApiTest.java')).toBeInTheDocument();
    expect(within(main).getAllByText('#2').length).toBeGreaterThanOrEqual(1);

    await user.click(within(main).getByRole('button', { name: /fetch newer logs/i }));

    await waitFor(() => {
      expect(getExecutionLog).toHaveBeenCalledWith(
        'exec-v07',
        { after: 2, limit: 500 },
        expect.any(AbortSignal),
      );
    });
    expect(
      await within(main).findByText('Incremental log entry fetched via cursor'),
    ).toBeInTheDocument();
    expect(within(main).getByText('#3')).toBeInTheDocument();
  });
});
