import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { ApiError } from '@/services/api/errors';
import { DEMO_EXECUTION_DETAILS, DEMO_TASK_DETAILS } from '@/services/mocks/demoFixtures';
import { createStubLiveClient } from '@/test/stubClient';
import type { TaskDetail, TaskOperation, TaskOperationDetail } from '@/types/domain';

function renderTaskRoute(
  taskId: string,
  overrides: Parameters<typeof createStubLiveClient>[0],
) {
  const apiClient = createStubLiveClient(overrides);
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });

  render(
    <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
      <MemoryRouter initialEntries={[`/tasks/${taskId}`]}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );

  return { apiClient, queryClient };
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

describe('Task execution, recovery, and operations history (Stage 10)', () => {
  it('executes an APPROVED task and handles 409 WRITE_NOT_ALLOWED with explicit enable-writes confirmation and retry', async () => {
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

    const updateProject = vi.fn().mockResolvedValue({
      data: {
        id: projectId,
        name: 'docgen-core',
        repositoryPath: '/workspace/docgen-core',
        repositoryStatus: 'AVAILABLE',
        repositoryWriteAllowed: true,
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
      },
      source: 'live' as const,
    });

    renderTaskRoute(taskId, {
      getTask: vi.fn().mockImplementation(async () => ({ data: currentTask, source: 'live' })),
      executeTask,
      updateProject,
    });

    const main = screen.getByRole('main');
    const executeBtn = await within(main).findByRole('button', { name: /execute plan/i });
    await user.click(executeBtn);

    const dialog = screen.getByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: /start execution/i }));

    // 409 WRITE_NOT_ALLOWED banner appears with explicit recovery action
    expect(
      await within(main).findByText(/\(WRITE_NOT_ALLOWED\)/i),
    ).toBeInTheDocument();
    expect(executeTask).toHaveBeenCalledTimes(1);
    expect(updateProject).not.toHaveBeenCalled();

    // User explicitly confirms enabling repositoryWriteAllowed and retrying execute
    await user.click(within(main).getByRole('button', { name: /enable writes & retry execute/i }));
    const confirmWritesDialog = screen.getByRole('dialog');
    expect(
      within(confirmWritesDialog).getByText(
        /enable repository writes for this project and start execution/i,
      ),
    ).toBeInTheDocument();
    await user.click(
      within(confirmWritesDialog).getByRole('button', { name: /enable writes & execute/i }),
    );

    await waitFor(() => {
      expect(updateProject).toHaveBeenCalledWith(projectId, { repositoryWriteAllowed: true });
      expect(executeTask).toHaveBeenCalledTimes(2);
    });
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
