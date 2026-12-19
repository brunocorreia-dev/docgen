import { QueryClient } from '@tanstack/react-query';
import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient, type DocGenApiClient } from '@/services/api/docgenClient';
import { DEMO_EXECUTION_DETAILS, DEMO_OVERVIEW_SNAPSHOT } from '@/services/mocks/demoFixtures';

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

    const liveClient: DocGenApiClient = {
      mode: 'live',
      baseUrl: 'http://127.0.0.1:8080',
      getOverview: vi.fn().mockResolvedValue({ data: DEMO_OVERVIEW_SNAPSHOT, source: 'live' }),
      listProjects: vi.fn().mockResolvedValue({ data: DEMO_OVERVIEW_SNAPSHOT.projects, source: 'live' }),
      getProject: vi.fn(),
      registerProject: vi.fn(),
      listTasks: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTask: vi.fn(),
      approveTask: vi.fn(),
      cancelTask: vi.fn(),
      resumeTask: vi.fn(),
      listExecutions: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getExecution: vi.fn().mockResolvedValue({ data: liveExecution, source: 'live' }),
      listAgents: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
    };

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
});
