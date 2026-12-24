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
import type { ProjectDetail, TaskDetail, TaskOperation, TaskOperationDetail } from '@/types/domain';

function makeProject(overrides: Partial<ProjectDetail> = {}): ProjectDetail {
  return {
    id: 'proj-exec-1',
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

function makeTask(overrides: Partial<TaskDetail>): TaskDetail {
  return {
    ...structuredClone(DEMO_TASK_DETAILS['TSK-042']!),
    pendingApproval: null,
    failure: null,
    allowedActions: {
      canApprove: false,
      canReject: false,
      canExecute: false,
      canCancel: false,
      canResume: false,
      canReplan: false,
      canDebug: false,
    },
    ...overrides,
  };
}

function NavHelper({ onReady }: { onReady: (navigate: ReturnType<typeof useNavigate>) => void }) {
  const navigate = useNavigate();
  onReady(navigate);
  return null;
}

function renderTaskRoute(
  taskId: string,
  overrides: Parameters<typeof createStubLiveClient>[0],
  options?: { baseUrl?: string; onNavigateReady?: (nav: ReturnType<typeof useNavigate>) => void },
) {
  const apiClient = createStubLiveClient({
    ...(options?.baseUrl ? { baseUrl: options.baseUrl } : {}),
    ...overrides,
  });
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });

  const view = render(
    <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
      <MemoryRouter initialEntries={[`/tasks/${taskId}`]}>
        {options?.onNavigateReady && <NavHelper onReady={options.onNavigateReady} />}
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );

  return { apiClient, queryClient, view };
}

describe('Task execution, recovery, and operations history (Stage 10 + P1-01 regressions)', () => {
  it('executes an APPROVED task and handles 409 WRITE_NOT_ALLOWED with explicit scope disclosure, confirmation, and retry', async () => {
    const user = userEvent.setup();
    const taskId = 'task-exec-1';
    const projectId = 'proj-exec-1';
    let currentTask = makeTask({
      id: taskId,
      projectId,
      projectName: 'docgen-core',
      status: 'APPROVED',
      allowedActions: {
        canApprove: false,
        canReject: false,
        canExecute: true,
        canCancel: true,
        canResume: false,
        canReplan: false,
        canDebug: false,
      },
    });
    let currentProject = makeProject({ id: projectId, repositoryWriteAllowed: false });

    let executeCalls = 0;
    const executeTask = vi.fn().mockImplementation(async () => {
      executeCalls += 1;
      if (executeCalls === 1) {
        throw new ApiError({
          kind: 'CONFLICT',
          status: 409,
          code: 'WRITE_NOT_ALLOWED',
          message: 'Repository writes are disabled for this project.',
          retryable: false,
        });
      }
      currentTask = {
        ...currentTask,
        status: 'EXECUTING',
        allowedActions: { ...currentTask.allowedActions, canExecute: false },
      };
      return {
        data: structuredClone(DEMO_EXECUTION_DETAILS['EXE-109']!),
        source: 'live' as const,
      };
    });

    const updateProject = vi.fn().mockImplementation(async () => {
      currentProject = { ...currentProject, repositoryWriteAllowed: true };
      return { data: currentProject, source: 'live' as const };
    });

    renderTaskRoute(taskId, {
      getTask: vi.fn().mockImplementation(async () => ({ data: currentTask, source: 'live' })),
      getProject: vi
        .fn()
        .mockImplementation(async () => ({ data: currentProject, source: 'live' })),
      executeTask,
      updateProject,
    });

    const main = screen.getByRole('main');
    await user.click(await within(main).findByRole('button', { name: /execute plan/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /start execution/i }),
    );

    // 409 WRITE_NOT_ALLOWED banner appears with explicit recovery action
    expect(await within(main).findByText(/\(WRITE_NOT_ALLOWED\)/i)).toBeInTheDocument();
    expect(executeTask).toHaveBeenCalledTimes(1);
    expect(updateProject).not.toHaveBeenCalled();

    // Open recovery dialog -> verify clear project-wide scope disclosure and cancel sends zero writes
    await user.click(within(main).getByRole('button', { name: /enable writes & retry execute/i }));
    let confirmWritesDialog = screen.getByRole('dialog');
    expect(
      within(confirmWritesDialog).getByText(/project-level write policy/i),
    ).toBeInTheDocument();
    expect(within(confirmWritesDialog).getByText(/not limited to this task/i)).toBeInTheDocument();
    await user.click(within(confirmWritesDialog).getByRole('button', { name: /^cancel$/i }));
    expect(updateProject).not.toHaveBeenCalled();
    expect(executeTask).toHaveBeenCalledTimes(1);

    // Confirm recovery -> PATCH project + POST execute succeed
    await user.click(within(main).getByRole('button', { name: /enable writes & retry execute/i }));
    confirmWritesDialog = screen.getByRole('dialog');
    await user.click(
      within(confirmWritesDialog).getByRole('button', { name: /enable writes & execute/i }),
    );

    await waitFor(() => {
      expect(updateProject).toHaveBeenCalledWith(projectId, { repositoryWriteAllowed: true });
      expect(executeTask).toHaveBeenCalledTimes(2);
    });
  });

  it('P1-01: blocks PATCH and POST when task is cancelled or plan changes on Backend while recovery dialog is open', async () => {
    const user = userEvent.setup();
    const taskId = 'task-stale-write';
    const projectId = 'proj-exec-1';
    let currentTask = makeTask({
      id: taskId,
      projectId,
      status: 'APPROVED',
      allowedActions: {
        canApprove: false,
        canReject: false,
        canExecute: true,
        canCancel: true,
        canResume: false,
        canReplan: false,
        canDebug: false,
      },
    });

    const executeTask = vi.fn().mockRejectedValue(
      new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'WRITE_NOT_ALLOWED',
        message: 'Repository writes are disabled.',
        retryable: false,
      }),
    );
    const updateProject = vi.fn();

    renderTaskRoute(taskId, {
      getTask: vi.fn().mockImplementation(async () => ({ data: currentTask, source: 'live' })),
      getProject: vi
        .fn()
        .mockResolvedValue({ data: makeProject({ id: projectId }), source: 'live' }),
      executeTask,
      updateProject,
    });

    const main = screen.getByRole('main');
    await user.click(await within(main).findByRole('button', { name: /execute plan/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /start execution/i }),
    );
    expect(await within(main).findByText(/\(WRITE_NOT_ALLOWED\)/i)).toBeInTheDocument();

    // Open enableWritesAndExecute dialog
    await user.click(within(main).getByRole('button', { name: /enable writes & retry execute/i }));
    const dialog = screen.getByRole('dialog');

    // Simulate external CLI/SSE cancellation BEFORE user clicks Confirm (cache still stale)
    currentTask = {
      ...currentTask,
      status: 'CANCELLED',
      allowedActions: { ...currentTask.allowedActions, canExecute: false },
    };

    await user.click(within(dialog).getByRole('button', { name: /enable writes & execute/i }));

    expect(
      await within(main).findByText(/action blocked — task or project context changed/i),
    ).toBeInTheDocument();
    expect(updateProject).not.toHaveBeenCalled();
    expect(executeTask).toHaveBeenCalledTimes(1);
  });

  it('P1-01: blocks PATCH and POST when approved plan version is replaced before confirmation', async () => {
    const user = userEvent.setup();
    const taskId = 'task-plan-replaced';
    const projectId = 'proj-exec-1';
    let currentTask = makeTask({
      id: taskId,
      projectId,
      status: 'APPROVED',
      allowedActions: {
        canApprove: false,
        canReject: false,
        canExecute: true,
        canCancel: true,
        canResume: false,
        canReplan: false,
        canDebug: false,
      },
    });

    const executeTask = vi.fn().mockRejectedValue(
      new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'WRITE_NOT_ALLOWED',
        message: 'Writes disabled.',
        retryable: false,
      }),
    );
    const updateProject = vi.fn();

    renderTaskRoute(taskId, {
      getTask: vi.fn().mockImplementation(async () => ({ data: currentTask, source: 'live' })),
      getProject: vi
        .fn()
        .mockResolvedValue({ data: makeProject({ id: projectId }), source: 'live' }),
      executeTask,
      updateProject,
    });

    const main = screen.getByRole('main');
    await user.click(await within(main).findByRole('button', { name: /execute plan/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /start execution/i }),
    );
    await within(main).findByText(/\(WRITE_NOT_ALLOWED\)/i);

    await user.click(within(main).getByRole('button', { name: /enable writes & retry execute/i }));

    // Replace plan v2 with v3 on Backend while dialog is open
    currentTask = {
      ...currentTask,
      plan: currentTask.plan ? { ...currentTask.plan, version: 3 } : null,
    };

    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /enable writes & execute/i }),
    );

    expect(await within(main).findByText(/approved plan changed/i)).toBeInTheDocument();
    expect(updateProject).not.toHaveBeenCalled();
    expect(executeTask).toHaveBeenCalledTimes(1);
  });

  it('P1-01: does NOT call POST /execute if PATCH /projects/{id} fails', async () => {
    const user = userEvent.setup();
    const taskId = 'task-patch-fail';
    const projectId = 'proj-exec-1';
    const task = makeTask({
      id: taskId,
      projectId,
      status: 'APPROVED',
      allowedActions: {
        canApprove: false,
        canReject: false,
        canExecute: true,
        canCancel: true,
        canResume: false,
        canReplan: false,
        canDebug: false,
      },
    });

    const executeTask = vi.fn().mockRejectedValue(
      new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'WRITE_NOT_ALLOWED',
        message: 'Writes disabled.',
        retryable: false,
      }),
    );
    const updateProject = vi.fn().mockRejectedValue(
      new ApiError({
        kind: 'PERMISSION_DENIED',
        status: 403,
        code: 'FORBIDDEN',
        message: 'Project write policy update rejected.',
        retryable: false,
      }),
    );

    renderTaskRoute(taskId, {
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      getProject: vi
        .fn()
        .mockResolvedValue({ data: makeProject({ id: projectId }), source: 'live' }),
      executeTask,
      updateProject,
    });

    const main = screen.getByRole('main');
    await user.click(await within(main).findByRole('button', { name: /execute plan/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /start execution/i }),
    );
    await within(main).findByText(/\(WRITE_NOT_ALLOWED\)/i);

    await user.click(within(main).getByRole('button', { name: /enable writes & retry execute/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /enable writes & execute/i }),
    );

    expect(
      await within(main).findByText(/project write policy update rejected/i),
    ).toBeInTheDocument();
    expect(updateProject).toHaveBeenCalledTimes(1);
    expect(executeTask).toHaveBeenCalledTimes(1);
  });

  it('P1-01: reports explicit partial outcome without auto-reverting when PATCH succeeds and POST /execute fails', async () => {
    const user = userEvent.setup();
    const taskId = 'task-partial-fail';
    const projectId = 'proj-exec-1';
    const task = makeTask({
      id: taskId,
      projectId,
      projectName: 'docgen-core',
      status: 'APPROVED',
      allowedActions: {
        canApprove: false,
        canReject: false,
        canExecute: true,
        canCancel: true,
        canResume: false,
        canReplan: false,
        canDebug: false,
      },
    });

    let execCount = 0;
    const executeTask = vi.fn().mockImplementation(async () => {
      execCount += 1;
      if (execCount === 1) {
        throw new ApiError({
          kind: 'CONFLICT',
          status: 409,
          code: 'WRITE_NOT_ALLOWED',
          message: 'Writes disabled.',
          retryable: false,
        });
      }
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'INVALID_STATE',
        message: 'Task transitioned to CANCELLED concurrently.',
        retryable: false,
      });
    });

    const updateProject = vi
      .fn()
      .mockResolvedValue({ data: makeProject({ id: projectId, repositoryWriteAllowed: true }), source: 'live' });

    renderTaskRoute(taskId, {
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      getProject: vi
        .fn()
        .mockResolvedValue({ data: makeProject({ id: projectId, repositoryWriteAllowed: false }), source: 'live' }),
      executeTask,
      updateProject,
    });

    const main = screen.getByRole('main');
    await user.click(await within(main).findByRole('button', { name: /execute plan/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /start execution/i }),
    );
    await within(main).findByText(/\(WRITE_NOT_ALLOWED\)/i);

    await user.click(within(main).getByRole('button', { name: /enable writes & retry execute/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /enable writes & execute/i }),
    );

    expect(
      await within(main).findByText(/partial outcome — repository writes are enabled on docgen-core/i),
    ).toBeInTheDocument();
    expect(within(main).getByText(/does not automatically revert it/i)).toBeInTheDocument();
    // PATCH called once to enable writes — NEVER auto-reverted!
    expect(updateProject).toHaveBeenCalledTimes(1);
    expect(updateProject).toHaveBeenCalledWith(projectId, { repositoryWriteAllowed: true });
  });

  it('P1-01: skips redundant PATCH if another session already enabled repositoryWriteAllowed before confirmation', async () => {
    const user = userEvent.setup();
    const taskId = 'task-already-enabled';
    const projectId = 'proj-exec-1';
    const task = makeTask({
      id: taskId,
      projectId,
      status: 'APPROVED',
      allowedActions: {
        canApprove: false,
        canReject: false,
        canExecute: true,
        canCancel: true,
        canResume: false,
        canReplan: false,
        canDebug: false,
      },
    });

    let execCount = 0;
    const executeTask = vi.fn().mockImplementation(async () => {
      execCount += 1;
      if (execCount === 1) {
        throw new ApiError({
          kind: 'CONFLICT',
          status: 409,
          code: 'WRITE_NOT_ALLOWED',
          message: 'Writes disabled.',
          retryable: false,
        });
      }
      return { data: structuredClone(DEMO_EXECUTION_DETAILS['EXE-109']!), source: 'live' };
    });
    const updateProject = vi.fn();

    renderTaskRoute(taskId, {
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      // Another session enabled repositoryWriteAllowed: true in the meantime
      getProject: vi
        .fn()
        .mockResolvedValue({ data: makeProject({ id: projectId, repositoryWriteAllowed: true }), source: 'live' }),
      executeTask,
      updateProject,
    });

    const main = screen.getByRole('main');
    await user.click(await within(main).findByRole('button', { name: /execute plan/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /start execution/i }),
    );
    await within(main).findByText(/\(WRITE_NOT_ALLOWED\)/i);

    await user.click(within(main).getByRole('button', { name: /enable writes & retry execute/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /enable writes & execute/i }),
    );

    await waitFor(() => {
      expect(executeTask).toHaveBeenCalledTimes(2);
    });
    expect(updateProject).not.toHaveBeenCalled();
  });

  it('P1-01: clears WRITE_NOT_ALLOWED error and closes dialogs on route navigation to another task, and prevents double-click duplicates', async () => {
    const user = userEvent.setup();
    const taskA = makeTask({
      id: 'task-A',
      projectId: 'proj-A',
      projectName: 'project-alpha',
      title: 'Task Alpha',
      status: 'APPROVED',
      allowedActions: {
        canApprove: false,
        canReject: false,
        canExecute: true,
        canCancel: true,
        canResume: false,
        canReplan: false,
        canDebug: false,
      },
    });
    const taskB = makeTask({
      id: 'task-B',
      projectId: 'proj-B',
      projectName: 'project-beta',
      title: 'Task Beta',
      status: 'APPROVED',
      allowedActions: {
        canApprove: false,
        canReject: false,
        canExecute: true,
        canCancel: true,
        canResume: false,
        canReplan: false,
        canDebug: false,
      },
    });

    let resolvePatch!: () => void;
    const patchPromise = new Promise<void>((res) => {
      resolvePatch = res;
    });

    const executeTask = vi.fn().mockRejectedValue(
      new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'WRITE_NOT_ALLOWED',
        message: 'Writes disabled on project-alpha.',
        retryable: false,
      }),
    );
    const updateProject = vi.fn().mockImplementation(async () => {
      await patchPromise;
      return { data: makeProject({ id: 'proj-A', repositoryWriteAllowed: true }), source: 'live' };
    });

    let navFn: ReturnType<typeof useNavigate> | null = null;
    renderTaskRoute(
      'task-A',
      {
        getTask: vi.fn().mockImplementation(async (id: string) => ({
          data: id === 'task-A' ? taskA : taskB,
          source: 'live',
        })),
        getProject: vi
          .fn()
          .mockResolvedValue({ data: makeProject({ id: 'proj-A' }), source: 'live' }),
        executeTask,
        updateProject,
      },
      {
        onNavigateReady: (nav) => {
          navFn = nav;
        },
      },
    );

    const main = screen.getByRole('main');
    await user.click(await within(main).findByRole('button', { name: /execute plan/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /start execution/i }),
    );
    expect(await within(main).findByText(/\(WRITE_NOT_ALLOWED\)/i)).toBeInTheDocument();

    // Open recovery dialog and rapid-click confirm twice -> single PATCH only
    await user.click(within(main).getByRole('button', { name: /enable writes & retry execute/i }));
    const confirmBtn = within(screen.getByRole('dialog')).getByRole('button', {
      name: /enable writes & execute/i,
    });
    await user.dblClick(confirmBtn);

    await waitFor(() => {
      expect(updateProject).toHaveBeenCalledTimes(1);
    });

    // Navigate to Task B while PATCH for Task A is still in flight -> Task B must NOT inherit error or fire executeTask!
    act(() => {
      navFn!('/tasks/task-B');
    });
    expect(await within(main).findByRole('heading', { name: 'Task Beta', level: 1 })).toBeInTheDocument();
    expect(within(main).queryByText(/\(WRITE_NOT_ALLOWED\)/i)).not.toBeInTheDocument();
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();

    // Resolve old PATCH from Task A -> must NOT trigger POST /execute for Task A or Task B!
    await act(async () => {
      resolvePatch();
      await Promise.resolve();
    });
    expect(executeTask).toHaveBeenCalledTimes(1);
  });

  it('invokes replanTask and debugTask when allowedActions authorize them on FAILED tasks', async () => {
    const user = userEvent.setup();
    const taskId = 'task-recover-1';
    const task = makeTask({
      id: taskId,
      status: 'FAILED',
      failure: {
        code: 'VALIDATION_FAILED',
        message: 'Verification command exited with code 1.',
        recoverable: true,
      },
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

    const replanTask = vi
      .fn()
      .mockResolvedValue({ data: { ...task, status: 'PLANNING' }, source: 'live' });
    const debugTask = vi
      .fn()
      .mockResolvedValue({ data: { ...task, status: 'EXECUTING' }, source: 'live' });

    renderTaskRoute(taskId, {
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      replanTask,
      debugTask,
    });

    const main = screen.getByRole('main');
    await user.click(await within(main).findByRole('button', { name: /debug verification/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /start debug run/i }),
    );

    await waitFor(() => {
      expect(debugTask).toHaveBeenCalledWith(taskId);
    });

    await user.click(within(main).getByRole('button', { name: /replan task/i }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: /replan task/i }),
    );

    await waitFor(() => {
      expect(replanTask).toHaveBeenCalledWith(taskId);
    });
  });

  it('highlights ROLLBACK_INCOMPLETE with verbatim failure message and handles 409 RESUME_CONFLICT', async () => {
    const user = userEvent.setup();
    const taskId = 'task-rollback-1';
    const rollbackMsg =
      'Could not revert src/AuthFilter.java: file was modified externally during rollback.';
    const task = makeTask({
      id: taskId,
      status: 'FAILED',
      failure: {
        code: 'ROLLBACK_INCOMPLETE',
        message: rollbackMsg,
        recoverable: true,
      },
      allowedActions: {
        canApprove: false,
        canReject: false,
        canExecute: false,
        canCancel: false,
        canResume: true,
        canReplan: false,
        canDebug: false,
      },
    });

    const resumeTask = vi.fn().mockRejectedValue(
      new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'RESUME_CONFLICT',
        message: 'Files written by this task changed on disk.',
        retryable: false,
      }),
    );

    renderTaskRoute(taskId, {
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      resumeTask,
    });

    const main = screen.getByRole('main');
    expect(
      await within(main).findByText(/incomplete rollback — repository files were left modified/i),
    ).toBeInTheDocument();
    expect(within(main).getAllByText(rollbackMsg).length).toBeGreaterThanOrEqual(1);

    await user.click(within(main).getByRole('button', { name: /resume task/i }));
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: /resume task/i }));

    expect(
      await within(main).findByText(/resume conflict — files written by this task changed on disk/i),
    ).toBeInTheDocument();
  });

  it('lists task operations with accurate comment attribution and loads on-demand operation details', async () => {
    const user = userEvent.setup();
    const taskId = 'task-ops-1';
    const task = makeTask({ id: taskId, status: 'COMPLETED' });

    const operations: TaskOperation[] = [
      {
        id: 'op-1',
        taskId,
        executionId: 'exec-12345678',
        stepIndex: 1,
        number: 1,
        kind: 'CHANGE_SET',
        status: 'REJECTED',
        summary: 'Add auth filter',
        files: [{ action: 'MODIFY', path: 'src/Auth.java', added: 5, removed: 1 }],
        warnings: [],
        command: null,
        correction: null,
        comment: 'Please use constant-time comparison.',
        createdAt: '2026-12-24T12:00:00Z',
        decidedAt: '2026-12-24T12:01:00Z',
        finishedAt: '2026-12-24T12:01:00Z',
      },
      {
        id: 'op-2',
        taskId,
        executionId: 'exec-12345678',
        stepIndex: null,
        number: 2,
        kind: 'COMMAND',
        status: 'OUTDATED',
        summary: 'Run unit tests',
        files: [],
        warnings: ['Workspace had untracked files.'],
        command: {
          name: 'test',
          line: ['./mvnw', '-q', 'test'],
          timeoutSeconds: 300,
          preapproved: false,
          outcome: 'EXITED',
          exitCode: 0,
          durationMillis: 4200,
        },
        correction: null,
        comment: 'Superseded because repository HEAD changed before execution.',
        createdAt: '2026-12-24T12:02:00Z',
        decidedAt: null,
        finishedAt: '2026-12-24T12:03:00Z',
      },
    ];

    const op2Detail: TaskOperationDetail = {
      ...operations[1]!,
      diffs: [],
      warnings: ['Workspace had untracked files.'],
      output: '[INFO] Tests run: 14, Failures: 0',
      outputCut: true,
    };

    const getTaskOperation = vi.fn().mockResolvedValue({ data: op2Detail, source: 'live' });

    renderTaskRoute(taskId, {
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskOperations: vi.fn().mockResolvedValue({ data: operations, source: 'live' }),
      getTaskOperation,
    });

    const main = screen.getByRole('main');
    const opsList = await within(main).findByRole('list', { name: /task operations list/i });
    const items = within(opsList).getAllByRole('listitem');
    expect(items).toHaveLength(2);

    // Comment attribution strictly distinguishes REJECTED (user) vs OUTDATED (DocGen)
    expect(within(items[0]!).getByText(/user rejection comment:/i)).toBeInTheDocument();
    expect(within(items[0]!).getByText(/constant-time comparison/i)).toBeInTheDocument();
    expect(within(items[1]!).getByText(/docgen note:/i)).toBeInTheDocument();
    expect(within(items[1]!).getByText(/superseded because repository head changed/i)).toBeInTheDocument();

    // Expand Operation #2 details on demand
    await user.click(within(items[1]!).getByRole('button', { name: /inspect details/i }));

    await waitFor(() => {
      expect(getTaskOperation).toHaveBeenCalledWith(taskId, 2, expect.any(AbortSignal));
    });
    expect(await within(items[1]!).findByText(/Tests run: 14, Failures: 0/i)).toBeInTheDocument();
    expect(within(items[1]!).getByText('OUTPUT TRUNCATED')).toBeInTheDocument();
    expect(
      within(items[1]!).getByText(/exit code 0 reflects the repository state at the time/i),
    ).toBeInTheDocument();
  });
});
