import { QueryClient } from '@tanstack/react-query';
import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';
import { DEMO_EXECUTION_DETAILS, DEMO_OVERVIEW_SNAPSHOT } from '@/services/mocks/demoFixtures';
import { createStubLiveClient } from '@/test/stubClient';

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

describe('Executions feature', () => {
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

  it('appends deduplicated live SSE execution.log entries in live mode and handles disconnect/reconnect', async () => {
    const sources: ControlledEventSource[] = [];
    const liveExecution = structuredClone(DEMO_EXECUTION_DETAILS['EXE-109']!);

    const liveClient = createStubLiveClient({
      getOverview: vi.fn().mockResolvedValue({ data: DEMO_OVERVIEW_SNAPSHOT, source: 'live' }),
      listProjects: vi.fn().mockResolvedValue({ data: DEMO_OVERVIEW_SNAPSHOT.projects, source: 'live' }),
      listTasks: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listExecutions: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getExecution: vi.fn().mockResolvedValue({ data: liveExecution, source: 'live' }),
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

    expect(sources).toHaveLength(1);
    act(() => {
      sources[0]!.emitOpen();
      sources[0]!.emitNamed('execution.log', {
        id: 'evt-log-live-1',
        type: 'execution.log',
        timestamp: '2026-12-19T03:20:00Z',
        taskId: 'TSK-041',
        executionId: 'EXE-109',
        payload: { level: 'INFO', source: 'Reviewer', message: '<script>alert(1)</script> Live check passed' },
      });
      // Duplicate frame with identical id must be ignored
      sources[0]!.emitNamed('execution.log', {
        id: 'evt-log-live-1',
        type: 'execution.log',
        timestamp: '2026-12-19T03:20:00Z',
        taskId: 'TSK-041',
        executionId: 'EXE-109',
        payload: { level: 'INFO', source: 'Reviewer', message: '<script>alert(1)</script> Live check passed' },
      });
    });

    // Live log appears once and untrusted angle-bracket text renders literally as safe text
    const liveMatches = await within(main).findAllByText(
      '<script>alert(1)</script> Live check passed',
    );
    expect(liveMatches).toHaveLength(1);

    // Simulate stream drop -> reconnect control appears cleanly
    act(() => {
      sources[0]!.emitError();
    });
    expect(await within(main).findByRole('button', { name: /reconnect sse/i })).toBeInTheDocument();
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
          id: 'exec-v07-log-1',
          sequence: 1,
          timestamp: '2026-12-24T12:00:00Z',
          level: 'INFO' as const,
          source: 'Execution',
          message: 'Initial execution log entry',
        },
        {
          id: 'exec-v07-log-2',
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
          id: 'exec-v07-log-3',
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
      expect(getExecutionLog).toHaveBeenCalledWith('exec-v07', { after: 2, limit: 200 });
    });
    expect(
      await within(main).findByText('Incremental log entry fetched via cursor'),
    ).toBeInTheDocument();
    expect(within(main).getByText('#3')).toBeInTheDocument();
  });
});
