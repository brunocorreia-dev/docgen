import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { ApiError } from '@/services/api/errors';
import { createStubLiveClient } from '@/test/stubClient';
import type { TaskDetail, TaskOperationDetail } from '@/types/domain';

const TASK_ID = '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b';
const EXEC_ID = '5a1d7c3e-8b2f-4e6a-9c0d-1f2e3d4c5b6a';

function makeTask(overrides: Partial<TaskDetail> = {}): TaskDetail {
  return {
    id: TASK_ID,
    projectId: 'proj-1',
    projectName: 'docgen-core',
    title: 'Harden login filter token validation',
    model: 'qwen3:8b',
    status: 'WAITING_APPROVAL',
    activeAgent: 'Executor',
    createdAt: '2026-12-22T15:00:00Z',
    updatedAt: '2026-12-22T15:04:00Z',
    objective: 'Validate token expiry before reaching controllers.',
    context: 'Managed by DocGen task state machine.',
    pendingApproval: {
      kind: 'OPERATION',
      version: 1,
      requestedAt: '2026-12-22T15:03:45Z',
    },
    progress: {
      completedSteps: 0,
      totalSteps: 2,
      currentStep: 'Add login filter',
    },
    failure: null,
    plan: {
      version: 2,
      summary: 'Introduce token expiry check and cover malformed tokens with unit tests.',
      approach: 'Plan v2 — 2 step(s).',
      generatedBy: 'Planner',
      generatedAt: '2026-12-22T15:01:00Z',
    },
    acceptanceCriteria: [
      { id: 'ac-1', description: 'Expired tokens return 401.', satisfied: false },
    ],
    steps: [
      {
        id: 'step-1',
        order: 1,
        origin: 'PLAN',
        title: 'Add login filter',
        description: 'Validate expiry before controller invocation.',
        agent: 'Executor',
        status: 'RUNNING',
        durationMs: null,
      },
    ],
    involvedAgents: ['Orchestrator', 'Planner', 'Executor'],
    affectedFiles: [],
    results: [],
    issues: [],
    approvals: [],
    history: [],
    allowedActions: {
      canApprove: true,
      canReject: true,
      canCancel: true,
      canResume: false,
    },
    ...overrides,
  };
}

function makeOperation(overrides: Partial<TaskOperationDetail> = {}): TaskOperationDetail {
  return {
    id: 'op-uuid-1',
    taskId: TASK_ID,
    executionId: EXEC_ID,
    number: 1,
    stepIndex: 1,
    kind: 'CHANGE_SET',
    status: 'WAITING_APPROVAL',
    summary: 'Checks the token expiry before the request reaches controllers.',
    warnings: ['Changes a file the plan did not name: src/App.java'],
    files: [
      { action: 'CREATE', path: 'src/LoginFilter.java', added: 28, removed: 0 },
      { action: 'MODIFY', path: 'src/App.java', added: 3, removed: 1 },
      { action: 'DELETE', path: 'src/LegacyAuth.java', added: 0, removed: 12 },
    ],
    command: null,
    correction: null,
    comment: null,
    createdAt: '2026-12-22T15:03:44Z',
    decidedAt: null,
    finishedAt: null,
    diffs: [
      { path: 'src/LoginFilter.java', diff: '@@ -0,0 +1,2 @@\n+public class LoginFilter {}\n' },
      { path: 'src/App.java', diff: '@@ -1,1 +1,2 @@\n-old line\n+new line\n+filter.check();\n' },
    ],
    output: null,
    outputCut: false,
    ...overrides,
  };
}

function renderTaskDetail(client: ReturnType<typeof createStubLiveClient>) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  const utils = render(
    <AppProviders apiClient={client} queryClient={queryClient} enableRealtime={false}>
      <MemoryRouter initialEntries={[`/tasks/${TASK_ID}`]}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );

  return { ...utils, queryClient };
}

describe('Task approvals — kind-aware human consent and fail-closed safety (P1-01)', () => {
  it('1. approves a PLAN with clear plan version context and sends { kind: "PLAN", version }', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'PLAN', version: 2, requestedAt: '2026-12-22T15:01:10Z' },
    });
    const approveTask = vi.fn().mockResolvedValue({
      data: makeTask({
        status: 'APPROVED',
        pendingApproval: null,
        allowedActions: { canApprove: false, canReject: false, canCancel: true, canResume: false },
      }),
      source: 'live',
    });
    const getTaskOperation = vi.fn();

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation,
      approveTask,
    });

    renderTaskDetail(client);

    expect(await screen.findByText(/Pending Plan Approval — Plan v2/i)).toBeInTheDocument();
    expect(screen.getByText(/authorizes the overall execution plan only/i)).toBeInTheDocument();
    expect(getTaskOperation).not.toHaveBeenCalled();

    await user.click(screen.getByRole('button', { name: /^approve plan$/i }));
    const dialog = screen.getByRole('dialog');
    expect(within(dialog).getByText('Approve task plan?')).toBeInTheDocument();
    expect(within(dialog).getByText(/Plan v2/i)).toBeInTheDocument();

    await user.click(within(dialog).getByRole('button', { name: /^approve plan$/i }));

    await waitFor(() => {
      expect(approveTask).toHaveBeenCalledTimes(1);
    });
    expect(approveTask).toHaveBeenCalledWith(TASK_ID, { kind: 'PLAN', version: 2 });
  });

  it('2. rejects a PLAN with required comment and sends { kind: "PLAN", version, comment }', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'PLAN', version: 2, requestedAt: '2026-12-22T15:01:10Z' },
    });
    const rejectTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'PLANNING', pendingApproval: null }),
      source: 'live',
    });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      rejectTask,
    });

    renderTaskDetail(client);

    await user.click(await screen.findByRole('button', { name: /^reject plan$/i }));
    const dialog = screen.getByRole('dialog');
    expect(within(dialog).getByText('Reject task plan?')).toBeInTheDocument();

    await user.type(within(dialog).getByLabelText(/rejection comment/i), 'Split step 1 into two');
    await user.click(within(dialog).getByRole('button', { name: /^reject plan$/i }));

    await waitFor(() => {
      expect(rejectTask).toHaveBeenCalledWith(TASK_ID, {
        kind: 'PLAN',
        version: 2,
        comment: 'Split step 1 into two',
      });
    });
  });

  it('3. approves a CHANGE_SET after showing affected files (CREATE/MODIFY/DELETE), diffs, warnings, and truncation notice', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 4, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op = makeOperation({ number: 4, outputCut: true });
    const getTaskOperation = vi.fn().mockResolvedValue({ data: op, source: 'live' });
    const approveTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation,
      approveTask,
    });

    renderTaskDetail(client);

    expect(
      await screen.findByText(/Pending File Changes Approval — Operation #4/i),
    ).toBeInTheDocument();
    expect(getTaskOperation).toHaveBeenCalledWith(TASK_ID, 4, expect.anything());

    // Never presents plan-approval wording for an operation
    expect(screen.queryByRole('button', { name: /approve plan/i })).not.toBeInTheDocument();

    // Affected files, operations, warnings, unified diff, and completeness notice are visible
    expect(screen.getAllByText('src/LoginFilter.java').length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText('src/App.java').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('src/LegacyAuth.java')).toBeInTheDocument();
    expect(screen.getByText('CREATE')).toBeInTheDocument();
    expect(screen.getByText('MODIFY')).toBeInTheDocument();
    expect(screen.getByText('DELETE')).toBeInTheDocument();
    expect(screen.getByText(/Changes a file the plan did not name/i)).toBeInTheDocument();
    expect(screen.getByText(/\+filter\.check\(\);/)).toBeInTheDocument();
    expect(screen.getByText(/Data completeness \/ truncation notice/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');
    expect(
      within(dialog).getByText(/Approve file changes \(Operation #4\)\?/i),
    ).toBeInTheDocument();

    await user.click(within(dialog).getByRole('button', { name: /^approve file changes$/i }));

    await waitFor(() => {
      expect(approveTask).toHaveBeenCalledWith(TASK_ID, { kind: 'OPERATION', version: 4 });
    });
  });

  it('4. rejects a CHANGE_SET with contextual copy and sends { kind: "OPERATION", version, comment }', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 4, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op = makeOperation({ number: 4 });
    const rejectTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: op, source: 'live' }),
      rejectTask,
    });

    renderTaskDetail(client);

    await user.click(await screen.findByRole('button', { name: /^reject file changes$/i }));
    const dialog = screen.getByRole('dialog');
    expect(within(dialog).getByText(/Reject file changes \(Operation #4\)\?/i)).toBeInTheDocument();
    expect(within(dialog).getByText(/propose a new change set/i)).toBeInTheDocument();

    await user.type(within(dialog).getByLabelText(/rejection comment/i), 'Do not touch App.java');
    await user.click(within(dialog).getByRole('button', { name: /^reject file changes$/i }));

    await waitFor(() => {
      expect(rejectTask).toHaveBeenCalledWith(TASK_ID, {
        kind: 'OPERATION',
        version: 4,
        comment: 'Do not touch App.java',
      });
    });
  });

  it('4b. approves a standalone DELETION operation with explicit destructive warning', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 5, requestedAt: '2026-12-22T15:04:00Z' },
    });
    const op = makeOperation({
      number: 5,
      kind: 'DELETION',
      files: [{ action: 'DELETE', path: 'src/ObsoleteFilter.java', added: 0, removed: 42 }],
      diffs: [],
    });
    const approveTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: op, source: 'live' }),
      approveTask,
    });

    renderTaskDetail(client);

    expect(
      await screen.findByText(/Pending File Deletion Approval — Operation #5/i),
    ).toBeInTheDocument();
    expect(screen.getByText(/permanently deletes the listed file/i)).toBeInTheDocument();
    expect(screen.getByText('src/ObsoleteFilter.java')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^approve file deletion$/i }));
    const dialog = screen.getByRole('dialog');
    expect(
      within(dialog).getByText(/Approve file deletion \(Operation #5\)\?/i),
    ).toBeInTheDocument();

    await user.click(within(dialog).getByRole('button', { name: /^approve file deletion$/i }));
    await waitFor(() => {
      expect(approveTask).toHaveBeenCalledWith(TASK_ID, { kind: 'OPERATION', version: 5 });
    });
  });

  it('5. approves a COMMAND showing read-only command line, argv tokens, and timeout limits', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 6, requestedAt: '2026-12-22T15:05:00Z' },
    });
    const op = makeOperation({
      number: 6,
      stepIndex: null,
      kind: 'COMMAND',
      summary: 'Run project test suite',
      warnings: [],
      files: [],
      diffs: [],
      command: {
        name: 'test',
        line: ['./mvnw', '-q', 'test'],
        timeoutSeconds: 600,
        preapproved: false,
        outcome: null,
        exitCode: null,
        durationMillis: null,
      },
    });
    const approveTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: op, source: 'live' }),
      approveTask,
    });

    renderTaskDetail(client);

    expect(
      await screen.findByText(/Pending Command Execution Approval — Operation #6/i),
    ).toBeInTheDocument();
    expect(screen.getByLabelText('Declared command line')).toHaveTextContent('./mvnw -q test');
    expect(screen.getByText('600s')).toBeInTheDocument();
    expect(screen.getByText(/Cannot be modified in the GUI/i)).toBeInTheDocument();
    // Ensure there is no editable input for the command line
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^approve command$/i }));
    const dialog = screen.getByRole('dialog');
    expect(
      within(dialog).getByText(/Approve command execution \(Operation #6\)\?/i),
    ).toBeInTheDocument();
    expect(within(dialog).getByText('./mvnw -q test')).toBeInTheDocument();

    await user.click(within(dialog).getByRole('button', { name: /^approve command$/i }));
    await waitFor(() => {
      expect(approveTask).toHaveBeenCalledWith(TASK_ID, { kind: 'OPERATION', version: 6 });
    });
  });

  it('6. rejects a COMMAND and sends { kind: "OPERATION", version, comment }', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 6, requestedAt: '2026-12-22T15:05:00Z' },
    });
    const op = makeOperation({
      number: 6,
      stepIndex: null,
      kind: 'COMMAND',
      files: [],
      diffs: [],
      command: {
        name: 'integration-test',
        line: ['./mvnw', 'verify'],
        timeoutSeconds: 900,
        preapproved: false,
        outcome: null,
        exitCode: null,
        durationMillis: null,
      },
    });
    const rejectTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: op, source: 'live' }),
      rejectTask,
    });

    renderTaskDetail(client);

    await user.click(await screen.findByRole('button', { name: /^reject command$/i }));
    const dialog = screen.getByRole('dialog');
    expect(
      within(dialog).getByText(/Reject command execution \(Operation #6\)\?/i),
    ).toBeInTheDocument();
    expect(within(dialog).getByText(/skips running "integration-test"/i)).toBeInTheDocument();

    await user.type(
      within(dialog).getByLabelText(/rejection comment/i),
      'Skip slow verify on battery power',
    );
    await user.click(within(dialog).getByRole('button', { name: /^reject command$/i }));

    await waitFor(() => {
      expect(rejectTask).toHaveBeenCalledWith(TASK_ID, {
        kind: 'OPERATION',
        version: 6,
        comment: 'Skip slow verify on battery power',
      });
    });
  });

  it('7. approves a CORRECTION showing origin, cause, title, description, files, and no-diff-yet notice', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 7, requestedAt: '2026-12-22T15:07:31Z' },
    });
    const op = makeOperation({
      number: 7,
      stepIndex: null,
      kind: 'CORRECTION',
      files: [],
      diffs: [],
      warnings: [],
      correction: {
        source: 'VERIFICATION',
        cause: 'The filter refuses test tokens that have no expiry date.',
        title: 'Add expiry timestamps to test tokens',
        description: 'Update test fixtures instead of weakening filter validation.',
        files: ['src/test/LoginTest.java'],
      },
    });
    const approveTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: op, source: 'live' }),
      approveTask,
    });

    renderTaskDetail(client);

    expect(
      await screen.findByText(/Pending Correction Step Approval — Operation #7/i),
    ).toBeInTheDocument();
    expect(screen.getByText('SOURCE: VERIFICATION')).toBeInTheDocument();
    expect(screen.getByText('Add expiry timestamps to test tokens')).toBeInTheDocument();
    expect(
      screen.getByText(/The filter refuses test tokens that have no expiry date/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Update test fixtures instead of weakening filter validation/i),
    ).toBeInTheDocument();
    expect(screen.getByText('src/test/LoginTest.java')).toBeInTheDocument();
    expect(screen.getByText(/NO DIFF YET · ADDS STEP ONLY/i)).toBeInTheDocument();
    expect(screen.getByText(/No files are modified now/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^approve correction$/i }));
    const dialog = screen.getByRole('dialog');
    expect(
      within(dialog).getByText(/Approve correction step \(Operation #7\)\?/i),
    ).toBeInTheDocument();
    expect(
      within(dialog).getByText(/No repository files are modified by accepting this step/i),
    ).toBeInTheDocument();

    await user.click(within(dialog).getByRole('button', { name: /^approve correction$/i }));
    await waitFor(() => {
      expect(approveTask).toHaveBeenCalledWith(TASK_ID, { kind: 'OPERATION', version: 7 });
    });
  });

  it('8. rejects a VERIFICATION-originated CORRECTION explaining task ends in FAILED (VALIDATION_FAILED)', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 7, requestedAt: '2026-12-22T15:07:31Z' },
    });
    const op = makeOperation({
      number: 7,
      stepIndex: null,
      kind: 'CORRECTION',
      files: [],
      diffs: [],
      correction: {
        source: 'VERIFICATION',
        cause: 'Unit test LoginTest failed with 401.',
        title: 'Fix test token expiry',
        description: 'Populate exp claim in LoginTest.',
        files: ['src/test/LoginTest.java'],
      },
    });
    const rejectTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'FAILED', pendingApproval: null }),
      source: 'live',
    });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: op, source: 'live' }),
      rejectTask,
    });

    renderTaskDetail(client);

    expect(
      await screen.findByText(/ends the task in FAILED \(VALIDATION_FAILED\)/i),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^reject correction$/i }));
    const dialog = screen.getByRole('dialog');
    expect(
      within(dialog).getByText(/ends the task in FAILED \(VALIDATION_FAILED\)/i),
    ).toBeInTheDocument();

    await user.type(within(dialog).getByLabelText(/rejection comment/i), 'I will fix manually');
    await user.click(within(dialog).getByRole('button', { name: /^reject correction$/i }));

    await waitFor(() => {
      expect(rejectTask).toHaveBeenCalledWith(TASK_ID, {
        kind: 'OPERATION',
        version: 7,
        comment: 'I will fix manually',
      });
    });
  });

  it('9. rejects a REVIEW-originated CORRECTION explaining task ends in COMPLETED with findings open', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 8, requestedAt: '2026-12-22T15:09:00Z' },
    });
    const op = makeOperation({
      number: 8,
      stepIndex: null,
      kind: 'CORRECTION',
      files: [],
      diffs: [],
      correction: {
        source: 'REVIEW',
        cause: 'Reviewer flagged missing null check on malformed JWT header.',
        title: 'Handle malformed JWT headers gracefully',
        description: 'Return 401 instead of throwing IllegalArgumentException.',
        files: ['src/LoginFilter.java'],
      },
    });
    const rejectTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'COMPLETED', pendingApproval: null }),
      source: 'live',
    });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: op, source: 'live' }),
      rejectTask,
    });

    renderTaskDetail(client);

    expect(await screen.findByText('SOURCE: REVIEW')).toBeInTheDocument();
    expect(
      screen.getByText(/ends the task in COMPLETED without adding the correction step/i),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^reject correction$/i }));
    const dialog = screen.getByRole('dialog');
    expect(
      within(dialog).getByText(/ends the task in COMPLETED without adding the correction step/i),
    ).toBeInTheDocument();

    await user.type(
      within(dialog).getByLabelText(/rejection comment/i),
      'Will address in a follow-up task',
    );
    await user.click(within(dialog).getByRole('button', { name: /^reject correction$/i }));

    await waitFor(() => {
      expect(rejectTask).toHaveBeenCalledWith(TASK_ID, {
        kind: 'OPERATION',
        version: 8,
        comment: 'Will address in a follow-up task',
      });
    });
  });

  it('10. blocks decisions fail-closed when Backend returns an unknown/unsupported Operation.kind', async () => {
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 9, requestedAt: '2026-12-22T15:10:00Z' },
    });
    const op = makeOperation({
      number: 9,
      kind: 'DB_MIGRATION',
      files: [],
      diffs: [],
      summary: 'Applies schema change',
    });
    const approveTask = vi.fn();
    const rejectTask = vi.fn();

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: op, source: 'live' }),
      approveTask,
      rejectTask,
    });

    renderTaskDetail(client);

    expect(
      await screen.findByText(/Unsupported Operation Kind \(DB_MIGRATION\) — Approval Blocked/i),
    ).toBeInTheDocument();
    expect(screen.getByText(/docgen operation show/i)).toBeInTheDocument();

    expect(screen.getByRole('button', { name: /approve operation/i })).toBeDisabled();
    expect(screen.getByRole('button', { name: /reject operation/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
    expect(rejectTask).not.toHaveBeenCalled();
  });

  it('11. blocks decisions fail-closed when loading operation details fails', async () => {
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 3, requestedAt: '2026-12-22T15:03:00Z' },
    });
    const approveTask = vi.fn();
    const rejectTask = vi.fn();

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockRejectedValue(
        new ApiError({
          kind: 'SERVER_ERROR',
          status: 500,
          code: 'INTERNAL_ERROR',
          message: 'Operation diff storage unavailable.',
        }),
      ),
      approveTask,
      rejectTask,
    });

    renderTaskDetail(client);

    expect(
      await screen.findByText(/Pending Operation Approval \(#3\) — Blocked/i),
    ).toBeInTheDocument();
    expect(screen.getByText(/Operation diff storage unavailable/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /approve operation/i })).toBeDisabled();
    expect(screen.getByRole('button', { name: /reject operation/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
    expect(rejectTask).not.toHaveBeenCalled();
  });

  it('12. blocks confirmation when the pending operation changes while the confirmation dialog is open', async () => {
    const user = userEvent.setup();
    const initialTask = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op1 = makeOperation({ number: 1 });
    const updatedTask = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 2, requestedAt: '2026-12-22T15:04:10Z' },
    });
    const op2 = makeOperation({
      number: 2,
      kind: 'COMMAND',
      files: [],
      diffs: [],
      command: {
        name: 'test',
        line: ['./mvnw', 'test'],
        timeoutSeconds: 300,
        preapproved: false,
        outcome: null,
        exitCode: null,
        durationMillis: null,
      },
    });

    const approveTask = vi.fn();
    const getTask = vi
      .fn()
      .mockResolvedValueOnce({ data: initialTask, source: 'live' })
      .mockResolvedValue({ data: updatedTask, source: 'live' });
    const getTaskOperation = vi.fn((_taskId: string, num: number) =>
      Promise.resolve({ data: num === 1 ? op1 : op2, source: 'live' as const }),
    );

    const client = createStubLiveClient({
      getTask,
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation,
      approveTask,
    });

    const { queryClient } = renderTaskDetail(client);

    // Open confirmation dialog for Operation #1 (CHANGE_SET)
    await user.click(await screen.findByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');
    expect(
      within(dialog).getByText(/Approve file changes \(Operation #1\)\?/i),
    ).toBeInTheDocument();

    // Simulate an SSE update invalidating the task query while the dialog is open
    await queryClient.invalidateQueries({ queryKey: ['task', TASK_ID] });

    await waitFor(() => {
      expect(
        within(dialog).getByText(/Pending approval changed — confirmation blocked/i),
      ).toBeInTheDocument();
    });
    expect(
      within(dialog).getByText(/changed from Operation #1 to Operation #2/i),
    ).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: /^approve file changes$/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
  });

  it('13. handles 409 APPROVAL_OUTDATED conflict from Backend and refreshes the pending operation', async () => {
    const user = userEvent.setup();
    const taskV1 = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const taskV2 = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 2, requestedAt: '2026-12-22T15:04:30Z' },
    });
    const op1 = makeOperation({ number: 1 });
    const op2 = makeOperation({
      number: 2,
      summary: 'Refreshed change set after disk change',
    });

    const getTask = vi
      .fn()
      .mockResolvedValueOnce({ data: taskV1, source: 'live' })
      .mockResolvedValue({ data: taskV2, source: 'live' });
    const getTaskOperation = vi.fn((_taskId: string, num: number) =>
      Promise.resolve({ data: num === 1 ? op1 : op2, source: 'live' as const }),
    );
    const approveTask = vi.fn().mockRejectedValue(
      new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'APPROVAL_OUTDATED',
        message: 'Operation #1 is outdated; pending approval is now Operation #2.',
      }),
    );

    const client = createStubLiveClient({
      getTask,
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation,
      approveTask,
    });

    renderTaskDetail(client);

    await user.click(await screen.findByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: /^approve file changes$/i }));

    // Conflict alert shown and latest operation (#2) loaded automatically
    expect(
      await screen.findByText(/Approval conflict — latest task state reloaded/i),
    ).toBeInTheDocument();
    expect(
      await screen.findByText(/Pending File Changes Approval — Operation #2/i),
    ).toBeInTheDocument();
  });

  it('14. prevents duplicate approval submissions on rapid repeated clicks', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op = makeOperation({ number: 1 });

    let resolveApprove!: (value: { data: TaskDetail; source: 'live' }) => void;
    const approveTask = vi.fn(
      () =>
        new Promise<{ data: TaskDetail; source: 'live' }>((resolve) => {
          resolveApprove = resolve;
        }),
    );

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: op, source: 'live' }),
      approveTask,
    });

    renderTaskDetail(client);

    await user.click(await screen.findByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');
    const confirmBtn = within(dialog).getByRole('button', { name: /^approve file changes$/i });

    // Trigger rapid double click before promise resolves
    await user.dblClick(confirmBtn);

    expect(approveTask).toHaveBeenCalledTimes(1);

    resolveApprove({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });

    await waitFor(() => {
      expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    });
  });

  it('15. blocks approval when required approval metadata is absent (never fabricates defaults)', async () => {
    const taskMissingPending = makeTask({
      status: 'WAITING_APPROVAL',
      pendingApproval: null,
    });
    const approveTask = vi.fn();
    const rejectTask = vi.fn();

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: taskMissingPending, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      approveTask,
      rejectTask,
    });

    renderTaskDetail(client);

    expect(
      await screen.findByText(/Pending Approval — Verification Required \(Decisions Blocked\)/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/did not provide valid pendingApproval metadata/i),
    ).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /approve decision/i })).toBeDisabled();
    expect(screen.getByRole('button', { name: /reject decision/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
    expect(rejectTask).not.toHaveBeenCalled();
  });
});
