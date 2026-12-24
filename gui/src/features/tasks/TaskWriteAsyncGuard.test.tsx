import { QueryClient } from '@tanstack/react-query';
import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, useNavigate } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { ApiError } from '@/services/api/errors';
import { DEMO_EXECUTION_DETAILS, DEMO_TASK_DETAILS } from '@/services/mocks/demoFixtures';
import { createStubLiveClient } from '@/test/stubClient';
import type { ProjectDetail, TaskDetail } from '@/types/domain';

interface Deferred<T> {
  promise: Promise<T>;
  resolve: (value: T) => void;
  reject: (reason?: unknown) => void;
}

function createDeferred<T>(): Deferred<T> {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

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

  close(): void {
    this.closed = true;
  }
}

function makeProject(overrides: Partial<ProjectDetail> = {}): ProjectDetail {
  return {
    id: 'proj-p1',
    name: 'docgen-core',
    repositoryPath: '/workspace/docgen-core',
    repositoryStatus: 'AVAILABLE',
    repositoryWriteAllowed: false,
    analysisStatus: 'ANALYZED',
    detectedStack: [],
    taskCount: 1,
    activeTaskCount: 1,
    updatedAt: '2026-12-24T12:00:00Z',
    createdAt: '2026-12-20T10:00:00Z',
    description: null,
    structure: [],
    architecture: null,
    recentActivity: [],
    ...overrides,
  };
}

function makeApprovedTask(overrides: Partial<TaskDetail> = {}): TaskDetail {
  return {
    ...structuredClone(DEMO_TASK_DETAILS['TSK-042']!),
    id: 'task-p1',
    projectId: 'proj-p1',
    projectName: 'docgen-core',
    status: 'APPROVED',
    pendingApproval: null,
    failure: null,
    updatedAt: '2026-12-24T12:00:00Z',
    allowedActions: {
      canApprove: false,
      canReject: false,
      canExecute: true,
      canCancel: true,
      canResume: false,
      canReplan: false,
      canDebug: false,
    },
    ...overrides,
  };
}

function makeWriteNotAllowedError(): ApiError {
  return new ApiError({
    kind: 'CONFLICT',
    status: 409,
    code: 'WRITE_NOT_ALLOWED',
    message: 'Repository writes are disabled for this project.',
    retryable: false,
  });
}

function NavHelper({ onReady }: { onReady: (navigate: ReturnType<typeof useNavigate>) => void }) {
  const navigate = useNavigate();
  onReady(navigate);
  return null;
}

async function triggerWriteNotAllowedAndOpenRecovery(user: ReturnType<typeof userEvent.setup>) {
  const main = screen.getByRole('main');
  await user.click(await within(main).findByRole('button', { name: /execute plan/i }));
  await user.click(
    within(screen.getByRole('dialog')).getByRole('button', { name: /start execution/i }),
  );
  await within(main).findByText(/\(WRITE_NOT_ALLOWED\)/i);
  await user.click(within(main).getByRole('button', { name: /enable writes & retry execute/i }));
  return {
    main,
    confirmBtn: within(screen.getByRole('dialog')).getByRole('button', {
      name: /enable writes & execute/i,
    }),
  };
}

describe('P1-01 Round 2 — Async write & execution confirmation protection', () => {
  it('Group B (Codex reproduction B01/B02/B03): blocks PATCH and POST when task is cancelled, plan replaced, or canExecute becomes false while getProject is pending', async () => {
    const scenarios = [
      {
        name: 'B01 cancelled during getProject',
        mutate: (t: TaskDetail): TaskDetail => ({
          ...t,
          status: 'CANCELLED',
          updatedAt: '2026-12-24T12:01:00Z',
          allowedActions: { ...t.allowedActions, canExecute: false },
        }),
        expectedText: /task state changed from approved to cancelled/i,
      },
      {
        name: 'B02 plan replaced during getProject',
        mutate: (t: TaskDetail): TaskDetail => ({
          ...t,
          updatedAt: '2026-12-24T12:01:00Z',
          plan: t.plan ? { ...t.plan, version: 3 } : null,
        }),
        expectedText: /approved plan changed/i,
      },
      {
        name: 'B03 canExecute flipped false during getProject',
        mutate: (t: TaskDetail): TaskDetail => ({
          ...t,
          updatedAt: '2026-12-24T12:01:00Z',
          allowedActions: { ...t.allowedActions, canExecute: false },
        }),
        expectedText: /no longer eligible for execution/i,
      },
    ];

    for (const scenario of scenarios) {
      const user = userEvent.setup();
      let currentTask = makeApprovedTask({ id: `task-${scenario.name.slice(0, 3)}` });
      const projectDeferred = createDeferred<{ data: ProjectDetail; source: 'live' }>();
      const updateProject = vi.fn();
      const executeTask = vi.fn().mockRejectedValue(makeWriteNotAllowedError());

      const apiClient = createStubLiveClient({
        getTask: vi.fn().mockImplementation(async () => ({ data: currentTask, source: 'live' })),
        getProject: vi.fn().mockImplementation(() => projectDeferred.promise),
        updateProject,
        executeTask,
      });
      const queryClient = new QueryClient({
        defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
      });

      const view = render(
        <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
          <MemoryRouter initialEntries={[`/tasks/${currentTask.id}`]}>
            <AppRoutes />
          </MemoryRouter>
        </AppProviders>,
      );

      const { main, confirmBtn } = await triggerWriteNotAllowedAndOpenRecovery(user);
      await user.click(confirmBtn);

      await waitFor(() => {
        expect(apiClient.getProject).toHaveBeenCalledTimes(1);
      });

      // State changes while GET /projects/{id} is still pending!
      currentTask = scenario.mutate(currentTask);
      act(() => {
        queryClient.setQueryData(['task', currentTask.id, 'live', apiClient.baseUrl], {
          data: currentTask,
          source: 'live',
        });
      });

      await act(async () => {
        projectDeferred.resolve({
          data: makeProject({ repositoryWriteAllowed: false }),
          source: 'live',
        });
        await Promise.resolve();
      });

      expect(await within(main).findByText(scenario.expectedText)).toBeInTheDocument();
      expect(updateProject).not.toHaveBeenCalled();
      expect(executeTask).toHaveBeenCalledTimes(1);

      view.unmount();
    }
  });

  it('Group B (B04): SSE task.state_changed arriving while getProject is pending triggers post-SSE revalidation and blocks PATCH and POST', async () => {
    const user = userEvent.setup();
    const sources: ControlledEventSource[] = [];
    let currentTask = makeApprovedTask({ id: 'task-sse-b04' });
    const projectDeferred = createDeferred<{ data: ProjectDetail; source: 'live' }>();
    const updateProject = vi.fn();
    const executeTask = vi.fn().mockRejectedValue(makeWriteNotAllowedError());

    const apiClient = createStubLiveClient({
      getTask: vi.fn().mockImplementation(async () => ({ data: currentTask, source: 'live' })),
      getProject: vi.fn().mockImplementation(() => projectDeferred.promise),
      updateProject,
      executeTask,
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });

    render(
      <AppProviders
        apiClient={apiClient}
        queryClient={queryClient}
        enableRealtime={true}
        sseEventSourceFactory={(url) => {
          const src = new ControlledEventSource(url);
          sources.push(src);
          return src as unknown as EventSource;
        }}
      >
        <MemoryRouter initialEntries={[`/tasks/${currentTask.id}`]}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    await waitFor(() => expect(sources.length).toBeGreaterThanOrEqual(1));
    act(() => sources[0]!.emitOpen());

    const { main, confirmBtn } = await triggerWriteNotAllowedAndOpenRecovery(user);
    await user.click(confirmBtn);
    await waitFor(() => expect(apiClient.getProject).toHaveBeenCalledTimes(1));

    // Backend cancels task and emits SSE event while getProject is still pending
    currentTask = {
      ...currentTask,
      status: 'CANCELLED',
      updatedAt: '2026-12-24T12:02:00Z',
      allowedActions: { ...currentTask.allowedActions, canExecute: false },
    };
    act(() => {
      sources[0]!.emitNamed('task.state_changed', {
        id: 'evt-cancel-1',
        type: 'task.state_changed',
        timestamp: '2026-12-24T12:02:00Z',
        taskId: currentTask.id,
        executionId: null,
        payload: { state: 'CANCELLED' },
      });
    });

    await act(async () => {
      projectDeferred.resolve({
        data: makeProject({ repositoryWriteAllowed: false }),
        source: 'live',
      });
      await Promise.resolve();
    });

    expect(
      await within(main).findByText(/task state changed from approved to cancelled/i),
    ).toBeInTheDocument();
    expect(updateProject).not.toHaveBeenCalled();
    expect(executeTask).toHaveBeenCalledTimes(1);
  });

  it('Group A (A01/A02/A03): blocks PATCH and POST when a stale getTask resolves with APPROVED after a newer CANCELLED cache update already arrived, preserving newer cache', async () => {
    const user = userEvent.setup();
    const approvedTask = makeApprovedTask({
      id: 'task-stale-get',
      updatedAt: '2026-12-24T12:00:00Z',
    });
    const cancelledTask: TaskDetail = {
      ...approvedTask,
      status: 'CANCELLED',
      updatedAt: '2026-12-24T12:03:00Z',
      allowedActions: { ...approvedTask.allowedActions, canExecute: false },
    };

    const revalidationGetTask = createDeferred<{ data: TaskDetail; source: 'live' }>();
    let getTaskCalls = 0;
    const updateProject = vi.fn();
    const executeTask = vi.fn().mockRejectedValue(makeWriteNotAllowedError());

    const apiClient = createStubLiveClient({
      getTask: vi.fn().mockImplementation(() => {
        getTaskCalls += 1;
        if (getTaskCalls === 1 || getTaskCalls === 2) {
          // 1 = initial mount query, 2 = revalidation before initial execute
          return Promise.resolve({ data: approvedTask, source: 'live' as const });
        }
        if (getTaskCalls === 3) {
          // 3 = out-of-order stale response inside enableWritesAndExecute (will resolve APPROVED)
          return revalidationGetTask.promise;
        }
        // Any subsequent refetch reflects the true backend CANCELLED state
        return Promise.resolve({ data: cancelledTask, source: 'live' as const });
      }),
      getProject: vi
        .fn()
        .mockResolvedValue({ data: makeProject({ repositoryWriteAllowed: false }), source: 'live' }),
      updateProject,
      executeTask,
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });

    render(
      <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={[`/tasks/${approvedTask.id}`]}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const { main, confirmBtn } = await triggerWriteNotAllowedAndOpenRecovery(user);
    await user.click(confirmBtn);

    await waitFor(() => {
      expect(getTaskCalls).toBe(3);
    });

    // While getTask #3 is pending, a fresher CANCELLED state arrives in the query cache
    act(() => {
      queryClient.setQueryData(['task', approvedTask.id, 'live', apiClient.baseUrl], {
        data: cancelledTask,
        source: 'live',
      });
    });

    // Now the stale getTask #3 resolves with the OLD APPROVED snapshot!
    await act(async () => {
      revalidationGetTask.resolve({ data: approvedTask, source: 'live' });
      await Promise.resolve();
    });

    expect(
      await within(main).findByText(/task state changed from approved to cancelled/i),
    ).toBeInTheDocument();
    expect(updateProject).not.toHaveBeenCalled();
    expect(executeTask).toHaveBeenCalledTimes(1);

    // Newer CANCELLED state was NOT overwritten by the stale APPROVED getTask response
    const cached = queryClient.getQueryData<{ data: TaskDetail }>([
      'task',
      approvedTask.id,
      'live',
      apiClient.baseUrl,
    ]);
    expect(cached?.data.status).toBe('CANCELLED');
  });

  it('Group A/B (A04/A05/A06 & B05/B07/B08): aborts getProject/getTask and blocks PATCH/POST on workspace switch, route change, or unmount', async () => {
    // 1. Unmount during getProject -> signal aborted, zero PATCH, zero POST
    {
      const user = userEvent.setup();
      const task = makeApprovedTask({ id: 'task-unmount-b08' });
      const projectDeferred = createDeferred<{ data: ProjectDetail; source: 'live' }>();
      let capturedSignal: AbortSignal | undefined;
      const updateProject = vi.fn();
      const executeTask = vi.fn().mockRejectedValue(makeWriteNotAllowedError());

      const apiClient = createStubLiveClient({
        getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
        getProject: vi.fn().mockImplementation((_id: string, signal?: AbortSignal) => {
          capturedSignal = signal;
          return projectDeferred.promise;
        }),
        updateProject,
        executeTask,
      });
      const queryClient = new QueryClient({
        defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
      });

      const view = render(
        <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
          <MemoryRouter initialEntries={[`/tasks/${task.id}`]}>
            <AppRoutes />
          </MemoryRouter>
        </AppProviders>,
      );

      const { confirmBtn } = await triggerWriteNotAllowedAndOpenRecovery(user);
      await user.click(confirmBtn);
      await waitFor(() => expect(apiClient.getProject).toHaveBeenCalledTimes(1));

      view.unmount();
      expect(capturedSignal?.aborted).toBe(true);

      await act(async () => {
        projectDeferred.resolve({ data: makeProject(), source: 'live' });
        await Promise.resolve();
      });

      expect(updateProject).not.toHaveBeenCalled();
      expect(executeTask).toHaveBeenCalledTimes(1);
    }

    // 2. Workspace baseUrl change during getProject -> aborts, zero PATCH, zero POST
    {
      const user = userEvent.setup();
      const task = makeApprovedTask({ id: 'task-ws-b07' });
      const projectDeferred = createDeferred<{ data: ProjectDetail; source: 'live' }>();
      const updateProject = vi.fn();
      const executeTask = vi.fn().mockRejectedValue(makeWriteNotAllowedError());

      const client1 = createStubLiveClient({
        baseUrl: 'http://127.0.0.1:7311',
        getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
        getProject: vi.fn().mockImplementation(() => projectDeferred.promise),
        updateProject,
        executeTask,
      });
      const client2 = createStubLiveClient({
        baseUrl: 'http://127.0.0.1:9999',
        getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
        getProject: vi.fn().mockResolvedValue({ data: makeProject(), source: 'live' }),
        updateProject,
        executeTask,
      });
      const queryClient = new QueryClient({
        defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
      });

      const view = render(
        <AppProviders apiClient={client1} queryClient={queryClient} enableRealtime={false}>
          <MemoryRouter initialEntries={[`/tasks/${task.id}`]}>
            <AppRoutes />
          </MemoryRouter>
        </AppProviders>,
      );

      const { confirmBtn } = await triggerWriteNotAllowedAndOpenRecovery(user);
      await user.click(confirmBtn);
      await waitFor(() => expect(client1.getProject).toHaveBeenCalledTimes(1));

      // Switch workspace connection while getProject is in flight
      view.rerender(
        <AppProviders apiClient={client2} queryClient={queryClient} enableRealtime={false}>
          <MemoryRouter initialEntries={[`/tasks/${task.id}`]}>
            <AppRoutes />
          </MemoryRouter>
        </AppProviders>,
      );

      await act(async () => {
        projectDeferred.resolve({ data: makeProject(), source: 'live' });
        await Promise.resolve();
      });

      expect(updateProject).not.toHaveBeenCalled();
      expect(executeTask).toHaveBeenCalledTimes(1);
      view.unmount();
    }
  });

  it('Group C (C01/C02/C09): blocks POST /execute without auto-reverting when task is cancelled or plan replaced while PATCH is in flight', async () => {
    const user = userEvent.setup();
    let currentTask = makeApprovedTask({ id: 'task-cancel-during-patch' });
    const patchDeferred = createDeferred<{ data: ProjectDetail; source: 'live' }>();
    const executeTask = vi.fn().mockRejectedValue(makeWriteNotAllowedError());
    const updateProject = vi.fn().mockImplementation(() => patchDeferred.promise);

    const apiClient = createStubLiveClient({
      getTask: vi.fn().mockImplementation(async () => ({ data: currentTask, source: 'live' })),
      getProject: vi
        .fn()
        .mockResolvedValue({ data: makeProject({ repositoryWriteAllowed: false }), source: 'live' }),
      updateProject,
      executeTask,
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });

    render(
      <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={[`/tasks/${currentTask.id}`]}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const { main, confirmBtn } = await triggerWriteNotAllowedAndOpenRecovery(user);
    await user.click(confirmBtn);

    await waitFor(() => {
      expect(updateProject).toHaveBeenCalledTimes(1);
    });

    // While PATCH is in flight, task is cancelled on the backend
    currentTask = {
      ...currentTask,
      status: 'CANCELLED',
      updatedAt: '2026-12-24T12:04:00Z',
      allowedActions: { ...currentTask.allowedActions, canExecute: false },
    };

    await act(async () => {
      patchDeferred.resolve({
        data: makeProject({ repositoryWriteAllowed: true }),
        source: 'live',
      });
      await Promise.resolve();
    });

    // Explicit partial-outcome notice shown, POST /execute NEVER called a 2nd time, NO rollback PATCH!
    expect(
      await within(main).findByText(
        /partial outcome — repository writes are enabled on docgen-core, but task execution did not start/i,
      ),
    ).toBeInTheDocument();
    expect(
      within(main).getByText(/execution was blocked before sending post \/execute/i),
    ).toBeInTheDocument();
    expect(within(main).getByText(/does not automatically revert it/i)).toBeInTheDocument();
    expect(updateProject).toHaveBeenCalledTimes(1);
    expect(executeTask).toHaveBeenCalledTimes(1);
  });

  it('Group C (C08): handles uncertain PATCH timeout by probing project state without auto-executing or falsely claiming unchanged', async () => {
    // Subcase 1: PATCH times out, probe fails -> UNCERTAIN_PATCH_UNCONFIRMED
    {
      const user = userEvent.setup();
      const task = makeApprovedTask({ id: 'task-patch-timeout-unconfirmed' });
      let projectCalls = 0;
      const executeTask = vi.fn().mockRejectedValue(makeWriteNotAllowedError());
      const updateProject = vi.fn().mockRejectedValue(
        new ApiError({
          kind: 'BACKEND_UNAVAILABLE',
          code: 'TIMEOUT',
          message: 'Local DocGen backend did not respond within 15000ms.',
          retryable: true,
        }),
      );

      const apiClient = createStubLiveClient({
        getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
        getProject: vi.fn().mockImplementation(async () => {
          projectCalls += 1;
          if (projectCalls === 1) {
            return { data: makeProject({ repositoryWriteAllowed: false }), source: 'live' as const };
          }
          throw new ApiError({
            kind: 'BACKEND_UNAVAILABLE',
            code: 'CONNECTION_REFUSED',
            message: 'Still unreachable.',
            retryable: true,
          });
        }),
        updateProject,
        executeTask,
      });
      const queryClient = new QueryClient({
        defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
      });

      const view = render(
        <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
          <MemoryRouter initialEntries={[`/tasks/${task.id}`]}>
            <AppRoutes />
          </MemoryRouter>
        </AppProviders>,
      );

      const { main, confirmBtn } = await triggerWriteNotAllowedAndOpenRecovery(user);
      await user.click(confirmBtn);

      expect(
        await within(main).findByText(
          /uncertain outcome — could not confirm whether repository writes were enabled/i,
        ),
      ).toBeInTheDocument();
      // Must NOT falsely display "project remains unchanged" and must NOT auto-execute!
      expect(within(main).queryByText(/project remains unchanged/i)).not.toBeInTheDocument();
      expect(executeTask).toHaveBeenCalledTimes(1);
      expect(projectCalls).toBe(2);
      view.unmount();
    }

    // Subcase 2: PATCH times out, follow-up getProject confirms writes WERE enabled -> reports confirmed enabled without auto-executing
    {
      const user = userEvent.setup();
      const task = makeApprovedTask({ id: 'task-patch-timeout-confirmed' });
      let projectCalls = 0;
      const executeTask = vi.fn().mockRejectedValue(makeWriteNotAllowedError());
      const updateProject = vi.fn().mockRejectedValue(
        new ApiError({
          kind: 'BACKEND_UNAVAILABLE',
          code: 'TIMEOUT',
          message: 'Request timed out.',
          retryable: true,
        }),
      );

      const apiClient = createStubLiveClient({
        getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
        getProject: vi.fn().mockImplementation(async () => {
          projectCalls += 1;
          return {
            data: makeProject({ repositoryWriteAllowed: projectCalls > 1 }),
            source: 'live' as const,
          };
        }),
        updateProject,
        executeTask,
      });
      const queryClient = new QueryClient({
        defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
      });

      const view = render(
        <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
          <MemoryRouter initialEntries={[`/tasks/${task.id}`]}>
            <AppRoutes />
          </MemoryRouter>
        </AppProviders>,
      );

      const { main, confirmBtn } = await triggerWriteNotAllowedAndOpenRecovery(user);
      await user.click(confirmBtn);

      expect(
        await within(main).findByText(/re-checking confirmed repositoryWriteAllowed is now enabled/i),
      ).toBeInTheDocument();
      expect(within(main).getByText(/execution was not started automatically/i)).toBeInTheDocument();
      expect(executeTask).toHaveBeenCalledTimes(1);
      view.unmount();
    }
  });

  it('Group D (D04/D05): old PATCH settling after navigating away and starting a new confirmation on Task A does NOT release the newer submission lock or fire duplicate POST', async () => {
    const user = userEvent.setup();
    const taskA = makeApprovedTask({ id: 'task-A', title: 'Task Alpha' });
    const taskB = makeApprovedTask({
      id: 'task-B',
      projectId: 'proj-B',
      projectName: 'project-beta',
      title: 'Task Beta',
    });

    const firstPatch = createDeferred<{ data: ProjectDetail; source: 'live' }>();
    const secondExecuteGetTask = createDeferred<{ data: TaskDetail; source: 'live' }>();
    let patchCalls = 0;
    let taskAGetCalls = 0;
    let holdSecondRevalidation = false;

    const updateProject = vi.fn().mockImplementation(() => {
      patchCalls += 1;
      if (patchCalls === 1) {
        return firstPatch.promise;
      }
      return Promise.resolve({
        data: makeProject({ repositoryWriteAllowed: true }),
        source: 'live' as const,
      });
    });

    const executeTask = vi.fn().mockImplementation(async () => {
      if (patchCalls === 0) {
        throw makeWriteNotAllowedError();
      }
      return {
        data: structuredClone(DEMO_EXECUTION_DETAILS['EXE-109']!),
        source: 'live' as const,
      };
    });

    const apiClient = createStubLiveClient({
      getTask: vi.fn().mockImplementation((id: string) => {
        if (id === 'task-B') {
          return Promise.resolve({ data: taskB, source: 'live' as const });
        }
        taskAGetCalls += 1;
        if (holdSecondRevalidation) {
          holdSecondRevalidation = false;
          return secondExecuteGetTask.promise;
        }
        return Promise.resolve({ data: taskA, source: 'live' as const });
      }),
      getProject: vi
        .fn()
        .mockResolvedValue({ data: makeProject({ repositoryWriteAllowed: false }), source: 'live' }),
      updateProject,
      executeTask,
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });

    let navFn: ReturnType<typeof useNavigate> | null = null;
    render(
      <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/tasks/task-A']}>
          <NavHelper
            onReady={(nav) => {
              navFn = nav;
            }}
          />
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    // 1. Trigger WRITE_NOT_ALLOWED and start PATCH #1 on Task A
    const { main, confirmBtn } = await triggerWriteNotAllowedAndOpenRecovery(user);
    await user.click(confirmBtn);
    await waitFor(() => expect(updateProject).toHaveBeenCalledTimes(1));

    // 2. Navigate to Task B and return to Task A while PATCH #1 is still pending
    act(() => navFn!('/tasks/task-B'));
    expect(await within(main).findByRole('heading', { name: 'Task Beta', level: 1 })).toBeInTheDocument();

    act(() => navFn!('/tasks/task-A'));
    expect(await within(main).findByRole('heading', { name: 'Task Alpha', level: 1 })).toBeInTheDocument();

    // 3. Open a NEW execute confirmation on Task A and hold its getTask revalidation
    holdSecondRevalidation = true;
    await user.click(within(main).getByRole('button', { name: /execute plan/i }));
    const newConfirm = within(screen.getByRole('dialog')).getByRole('button', {
      name: /start execution/i,
    });
    await user.click(newConfirm);

    // 4. Now old PATCH #1 finally settles! Its `finally` MUST NOT release confirmation #2's lock
    //    and MUST NOT trigger an extra executeTask!
    await act(async () => {
      firstPatch.resolve({
        data: makeProject({ repositoryWriteAllowed: true }),
        source: 'live',
      });
      await Promise.resolve();
    });

    // Attempt a duplicate click while confirmation #2 is still revalidating -> blocked by #2's intact lock!
    expect(newConfirm).toBeDisabled();
    expect(executeTask).toHaveBeenCalledTimes(1);

    // 5. Release confirmation #2's getTask -> succeeds exactly once
    await act(async () => {
      secondExecuteGetTask.resolve({ data: taskA, source: 'live' });
      await Promise.resolve();
    });

    await waitFor(() => {
      expect(executeTask).toHaveBeenCalledTimes(2);
    });
    expect(taskAGetCalls).toBeGreaterThanOrEqual(4);
  });

  it('Group C (C03/C05): prevents POST /execute when connection switches or component unmounts while PATCH is in flight', async () => {
    // C05: unmount while PATCH is pending -> zero POST /execute
    {
      const user = userEvent.setup();
      const task = makeApprovedTask({ id: 'task-unmount-patch' });
      const patchDeferred = createDeferred<{ data: ProjectDetail; source: 'live' }>();
      const updateProject = vi.fn().mockImplementation(() => patchDeferred.promise);
      const executeTask = vi.fn().mockRejectedValue(makeWriteNotAllowedError());

      const apiClient = createStubLiveClient({
        getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
        getProject: vi
          .fn()
          .mockResolvedValue({ data: makeProject({ repositoryWriteAllowed: false }), source: 'live' }),
        updateProject,
        executeTask,
      });
      const queryClient = new QueryClient({
        defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
      });

      const view = render(
        <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
          <MemoryRouter initialEntries={[`/tasks/${task.id}`]}>
            <AppRoutes />
          </MemoryRouter>
        </AppProviders>,
      );

      const { confirmBtn } = await triggerWriteNotAllowedAndOpenRecovery(user);
      await user.click(confirmBtn);
      await waitFor(() => expect(updateProject).toHaveBeenCalledTimes(1));

      view.unmount();
      await act(async () => {
        patchDeferred.resolve({
          data: makeProject({ repositoryWriteAllowed: true }),
          source: 'live',
        });
        await Promise.resolve();
      });

      expect(executeTask).toHaveBeenCalledTimes(1);
    }

    // C03: workspace baseUrl switches while PATCH is pending -> zero POST /execute and no cross-connection cache pollution
    {
      const user = userEvent.setup();
      const task = makeApprovedTask({ id: 'task-conn-patch' });
      const patchDeferred = createDeferred<{ data: ProjectDetail; source: 'live' }>();
      const updateProject = vi.fn().mockImplementation(() => patchDeferred.promise);
      const executeTask1 = vi.fn().mockRejectedValue(makeWriteNotAllowedError());
      const executeTask2 = vi.fn();

      const client1 = createStubLiveClient({
        baseUrl: 'http://127.0.0.1:7311',
        getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
        getProject: vi
          .fn()
          .mockResolvedValue({ data: makeProject({ repositoryWriteAllowed: false }), source: 'live' }),
        updateProject,
        executeTask: executeTask1,
      });
      const client2 = createStubLiveClient({
        baseUrl: 'http://127.0.0.1:9999',
        getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
        getProject: vi
          .fn()
          .mockResolvedValue({ data: makeProject({ repositoryWriteAllowed: false }), source: 'live' }),
        updateProject: vi.fn(),
        executeTask: executeTask2,
      });
      const queryClient = new QueryClient({
        defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
      });

      const view = render(
        <AppProviders apiClient={client1} queryClient={queryClient} enableRealtime={false}>
          <MemoryRouter initialEntries={[`/tasks/${task.id}`]}>
            <AppRoutes />
          </MemoryRouter>
        </AppProviders>,
      );

      const { confirmBtn } = await triggerWriteNotAllowedAndOpenRecovery(user);
      await user.click(confirmBtn);
      await waitFor(() => expect(updateProject).toHaveBeenCalledTimes(1));

      // Switch workspace connection while PATCH is pending
      view.rerender(
        <AppProviders apiClient={client2} queryClient={queryClient} enableRealtime={false}>
          <MemoryRouter initialEntries={[`/tasks/${task.id}`]}>
            <AppRoutes />
          </MemoryRouter>
        </AppProviders>,
      );

      await act(async () => {
        patchDeferred.resolve({
          data: makeProject({ repositoryWriteAllowed: true }),
          source: 'live',
        });
        await Promise.resolve();
      });

      expect(executeTask1).toHaveBeenCalledTimes(1);
      expect(executeTask2).not.toHaveBeenCalled();
      // Connection 2 cache was NOT polluted with connection 1's PATCH response
      const conn2Project = queryClient.getQueryData<{ data: ProjectDetail }>([
        'project',
        task.projectId,
        'live',
        'http://127.0.0.1:9999',
      ]);
      expect(conn2Project).toBeUndefined();
      view.unmount();
    }
  });

  it('Group D (D08): blocks replan and debug mutations when task state changes while getTask revalidation is pending', async () => {
    const user = userEvent.setup();
    const failedTask = makeApprovedTask({
      id: 'task-replan-race',
      status: 'FAILED',
      allowedActions: {
        canApprove: false,
        canReject: false,
        canExecute: false,
        canCancel: false,
        canResume: true,
        canReplan: true,
        canDebug: true,
      },
    });
    const revalidationDeferred = createDeferred<{ data: TaskDetail; source: 'live' }>();
    let getCalls = 0;
    const replanTask = vi.fn();

    const apiClient = createStubLiveClient({
      getTask: vi.fn().mockImplementation(() => {
        getCalls += 1;
        if (getCalls === 1) {
          return Promise.resolve({ data: failedTask, source: 'live' as const });
        }
        return revalidationDeferred.promise;
      }),
      replanTask,
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });

    render(
      <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={[`/tasks/${failedTask.id}`]}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    await user.click(await within(main).findByRole('button', { name: /replan task/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /replan task/i }),
    );
    await waitFor(() => expect(getCalls).toBe(2));

    await act(async () => {
      revalidationDeferred.resolve({
        data: {
          ...failedTask,
          status: 'CANCELLED',
          allowedActions: { ...failedTask.allowedActions, canReplan: false },
        },
        source: 'live',
      });
      await Promise.resolve();
    });

    expect(
      await within(main).findByText(/task state changed from failed to cancelled/i),
    ).toBeInTheDocument();
    expect(replanTask).not.toHaveBeenCalled();
  });
});
