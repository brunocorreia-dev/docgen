import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, useNavigate } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { ApiError } from '@/services/api/errors';
import { createStubLiveClient } from '@/test/stubClient';
import type { TaskDetail, TaskOperationDetail } from '@/types/domain';

const TASK_ID = '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b';
const OTHER_TASK_ID = '11111111-2222-4333-8444-555555555555';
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

function TestRouteBridge({ onReady }: { onReady: (navigate: ReturnType<typeof useNavigate>) => void }) {
  const navigate = useNavigate();
  onReady(navigate);
  return null;
}

function renderTaskDetail(
  client: ReturnType<typeof createStubLiveClient>,
  initialTaskId = TASK_ID,
) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  let navFn: ReturnType<typeof useNavigate> | null = null;

  const utils = render(
    <AppProviders apiClient={client} queryClient={queryClient} enableRealtime={false}>
      <MemoryRouter initialEntries={[`/tasks/${initialTaskId}`]}>
        <TestRouteBridge
          onReady={(fn) => {
            navFn = fn;
          }}
        />
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );

  return {
    ...utils,
    queryClient,
    navigateTo: (path: string) => {
      if (!navFn) {
        throw new Error('TestRouteBridge did not register navigate');
      }
      navFn(path);
    },
  };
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
    expect(screen.getByText(/authorizes the planned workflow/i)).toBeInTheDocument();
    expect(screen.getByText(/pre-approved/i)).toBeInTheDocument();
    expect(getTaskOperation).not.toHaveBeenCalled();

    await user.click(screen.getByRole('button', { name: /^approve plan$/i }));
    const dialog = screen.getByRole('dialog');
    expect(within(dialog).getByText('Approve task plan?')).toBeInTheDocument();
    expect(within(dialog).getByText(/Plan v2/i)).toBeInTheDocument();
    expect(within(dialog).getByText(/configured authorization policy/i)).toBeInTheDocument();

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

  it('3. approves a valid CHANGE_SET after showing affected files (CREATE/MODIFY), ordered diffs, and warnings', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 4, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op = makeOperation({ number: 4 });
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

    // Affected files, operations, warnings, and unified diffs are visible
    expect(screen.getAllByText('src/LoginFilter.java').length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText('src/App.java').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('CREATE')).toBeInTheDocument();
    expect(screen.getByText('MODIFY')).toBeInTheDocument();
    expect(screen.getByText(/Changes a file the plan did not name/i)).toBeInTheDocument();
    expect(screen.getByText(/\+filter\.check\(\);/)).toBeInTheDocument();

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

  it('4b. approves a standalone DELETION operation with matching diff and explicit destructive warning', async () => {
    const user = userEvent.setup();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 5, requestedAt: '2026-12-22T15:04:00Z' },
    });
    const op = makeOperation({
      number: 5,
      kind: 'DELETION',
      files: [{ action: 'DELETE', path: 'src/ObsoleteFilter.java', added: 0, removed: 42 }],
      diffs: [
        {
          path: 'src/ObsoleteFilter.java',
          diff: '@@ -1,2 +0,0 @@\n-public class ObsoleteFilter {}\n',
        },
      ],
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
    expect(screen.getAllByText('src/ObsoleteFilter.java').length).toBeGreaterThanOrEqual(1);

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
      within(dialog).getByText(/No repository files are modified by this decision/i),
    ).toBeInTheDocument();
    expect(
      within(dialog).getByText(/configured authorization policy, including any existing pre-approvals/i),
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
      expect(
        within(dialog).getByText(/changed from Operation #1 to Operation #2/i),
      ).toBeInTheDocument();
    });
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

describe('Task approvals — Round 2 regressions: diff integrity (P1-01), task identity (P1-02), and pre-approved command copy (P2-02)', () => {
  it('P1-01: blocks CHANGE_SET with empty diffs and never calls approveTask', async () => {
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op = makeOperation({ number: 1, diffs: [] });
    const approveTask = vi.fn();

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: op, source: 'live' }),
      approveTask,
    });

    renderTaskDetail(client);

    expect(
      await screen.findByText(/Incomplete or Inconsistent Operation Details \(#1\) — Approval Blocked/i),
    ).toBeInTheDocument();
    expect(screen.getByText(/returned no diff entries to review/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /approve operation/i })).toBeDisabled();
    expect(screen.getByRole('button', { name: /reject operation/i })).toBeDisabled();
    expect(screen.getByRole('button', { name: /reload operation details/i })).toBeEnabled();
    expect(approveTask).not.toHaveBeenCalled();
  });

  it('P1-01: blocks CHANGE_SET with fewer diffs than files, more diffs than files, path mismatch, swapped order, and contradictory DELETE', async () => {
    const cases: Array<{ label: string; op: TaskOperationDetail; expectedMsg: RegExp }> = [
      {
        label: 'fewer diffs than files',
        op: makeOperation({
          number: 2,
          diffs: [{ path: 'src/LoginFilter.java', diff: '@@ -0,0 +1,1 @@\n+x\n' }],
        }),
        expectedMsg: /received 1 diff entry/i,
      },
      {
        label: 'more diffs than files',
        op: makeOperation({
          number: 3,
          files: [{ action: 'MODIFY', path: 'src/App.java', added: 1, removed: 1 }],
          diffs: [
            { path: 'src/App.java', diff: '@@ -1,1 +1,1 @@\n-a\n+b\n' },
            { path: 'src/Extra.java', diff: '@@ -0,0 +1,1 @@\n+c\n' },
          ],
        }),
        expectedMsg: /received 2 diff entry/i,
      },
      {
        label: 'mismatched path',
        op: makeOperation({
          number: 4,
          files: [{ action: 'MODIFY', path: 'src/App.java', added: 1, removed: 1 }],
          diffs: [{ path: 'src/Other.java', diff: '@@ -1,1 +1,1 @@\n-a\n+b\n' }],
        }),
        expectedMsg: /mismatched diff ordering or paths/i,
      },
      {
        label: 'swapped order',
        op: makeOperation({
          number: 5,
          diffs: [
            { path: 'src/App.java', diff: '@@ -1,1 +1,2 @@\n-old\n+new\n' },
            { path: 'src/LoginFilter.java', diff: '@@ -0,0 +1,2 @@\n+class LoginFilter {}\n' },
          ],
        }),
        expectedMsg: /mismatched diff ordering or paths/i,
      },
      {
        label: 'contradictory DELETE inside CHANGE_SET',
        op: makeOperation({
          number: 6,
          files: [
            { action: 'CREATE', path: 'src/LoginFilter.java', added: 2, removed: 0 },
            { action: 'DELETE', path: 'src/Legacy.java', added: 0, removed: 10 },
          ],
          diffs: [
            { path: 'src/LoginFilter.java', diff: '@@ -0,0 +1,2 @@\n+a\n' },
            { path: 'src/Legacy.java', diff: '@@ -1,1 +0,0 @@\n-b\n' },
          ],
        }),
        expectedMsg: /marked CHANGE_SET, but lists file "src\/Legacy\.java" with action DELETE/i,
      },
    ];

    for (const c of cases) {
      const approveTask = vi.fn();
      const task = makeTask({
        pendingApproval: { kind: 'OPERATION', version: c.op.number, requestedAt: '2026-12-22T15:03:45Z' },
      });
      const client = createStubLiveClient({
        getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
        listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
        listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
        getTaskOperation: vi.fn().mockResolvedValue({ data: c.op, source: 'live' }),
        approveTask,
      });

      const { unmount } = renderTaskDetail(client);
      expect(
        await screen.findByText(
          new RegExp(`Incomplete or Inconsistent Operation Details \\(#${c.op.number}\\) — Approval Blocked`, 'i'),
        ),
      ).toBeInTheDocument();
      expect(screen.getByText(c.expectedMsg)).toBeInTheDocument();
      expect(screen.getByRole('button', { name: /approve operation/i })).toBeDisabled();
      expect(approveTask).not.toHaveBeenCalled();
      unmount();
    }
  });

  it('P1-01: blocks DELETION when required diffs are missing and never calls approveTask', async () => {
    const approveTask = vi.fn();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 8, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op = makeOperation({
      number: 8,
      kind: 'DELETION',
      files: [{ action: 'DELETE', path: 'src/Old.java', added: 0, removed: 12 }],
      diffs: [],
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
      await screen.findByText(/Incomplete or Inconsistent Operation Details \(#8\) — Approval Blocked/i),
    ).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /approve operation/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
  });

  it('P1-01: allows valid empty file CREATE with matching empty string diff ("")', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 9, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op = makeOperation({
      number: 9,
      files: [{ action: 'CREATE', path: 'src/.gitkeep', added: 0, removed: 0 }],
      diffs: [{ path: 'src/.gitkeep', diff: '' }],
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
      await screen.findByText(/Pending File Changes Approval — Operation #9/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/No textual diff lines returned for this empty file/i),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: /^approve file changes$/i }));

    await waitFor(() => {
      expect(approveTask).toHaveBeenCalledWith(TASK_ID, { kind: 'OPERATION', version: 9 });
    });
  });

  it('P1-01: invalidates open confirmation dialog if operation details become inconsistent during refetch', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const validOp = makeOperation({ number: 1 });
    const corruptedOp = makeOperation({ number: 1, diffs: [] });

    const getTaskOperation = vi
      .fn()
      .mockResolvedValueOnce({ data: validOp, source: 'live' })
      .mockResolvedValue({ data: corruptedOp, source: 'live' });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation,
      approveTask,
    });

    const { queryClient } = renderTaskDetail(client);

    await user.click(await screen.findByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');

    // Invalidate operation query -> refetch returns inconsistent diffs
    await queryClient.invalidateQueries({ queryKey: ['task-operation', TASK_ID, 1] });

    await waitFor(() => {
      expect(
        within(dialog).getByText(/Pending approval changed — confirmation blocked/i),
      ).toBeInTheDocument();
    });
    expect(within(dialog).getByRole('button', { name: /^approve file changes$/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
  });

  it('P1-01: recovers when Reload Operation Details fetches valid diffs and then approves cleanly', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const badOp = makeOperation({ number: 1, diffs: [] });
    const goodOp = makeOperation({ number: 1 });

    const getTaskOperation = vi
      .fn()
      .mockResolvedValueOnce({ data: badOp, source: 'live' })
      .mockResolvedValue({ data: goodOp, source: 'live' });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation,
      approveTask,
    });

    renderTaskDetail(client);

    expect(
      await screen.findByText(/Incomplete or Inconsistent Operation Details \(#1\) — Approval Blocked/i),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /reload operation details/i }));

    expect(
      await screen.findByText(/Pending File Changes Approval — Operation #1/i),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: /^approve file changes$/i }));

    await waitFor(() => {
      expect(approveTask).toHaveBeenCalledWith(TASK_ID, { kind: 'OPERATION', version: 1 });
    });
  });

  it('P1-02: closes confirmation dialog on route navigation from Task A to Task B even when both have Operation #1', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn();
    const taskA = makeTask({
      id: TASK_ID,
      title: 'Task A',
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const taskB = makeTask({
      id: OTHER_TASK_ID,
      title: 'Task B',
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const opA = makeOperation({ id: 'op-task-a', taskId: TASK_ID, number: 1 });
    const opB = makeOperation({ id: 'op-task-b', taskId: OTHER_TASK_ID, number: 1 });

    const client = createStubLiveClient({
      getTask: vi.fn((id: string) =>
        Promise.resolve({ data: id === OTHER_TASK_ID ? taskB : taskA, source: 'live' as const }),
      ),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn((id: string) =>
        Promise.resolve({ data: id === OTHER_TASK_ID ? opB : opA, source: 'live' as const }),
      ),
      approveTask,
    });

    const { navigateTo } = renderTaskDetail(client, TASK_ID);

    await user.click(await screen.findByRole('button', { name: /^approve file changes$/i }));
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(within(screen.getByRole('dialog')).getByText(new RegExp(TASK_ID))).toBeInTheDocument();

    // Navigate to Task B while dialog is open
    navigateTo(`/tasks/${OTHER_TASK_ID}`);

    await waitFor(() => {
      expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    });
    expect(await screen.findByText('Task B')).toBeInTheDocument();
    expect(approveTask).not.toHaveBeenCalled();
  });

  it('P1-02: closes PLAN confirmation dialog on route navigation from Task A v2 to Task B v2', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn();
    const taskA = makeTask({
      id: TASK_ID,
      title: 'Task A Plan',
      pendingApproval: { kind: 'PLAN', version: 2, requestedAt: '2026-12-22T15:01:10Z' },
    });
    const taskB = makeTask({
      id: OTHER_TASK_ID,
      title: 'Task B Plan',
      pendingApproval: { kind: 'PLAN', version: 2, requestedAt: '2026-12-22T15:01:10Z' },
    });

    const client = createStubLiveClient({
      getTask: vi.fn((id: string) =>
        Promise.resolve({ data: id === OTHER_TASK_ID ? taskB : taskA, source: 'live' as const }),
      ),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      approveTask,
    });

    const { navigateTo } = renderTaskDetail(client, TASK_ID);
    await user.click(await screen.findByRole('button', { name: /^approve plan$/i }));
    expect(screen.getByRole('dialog')).toBeInTheDocument();

    navigateTo(`/tasks/${OTHER_TASK_ID}`);
    await waitFor(() => {
      expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    });
    expect(await screen.findByText('Task B Plan')).toBeInTheDocument();
    expect(approveTask).not.toHaveBeenCalled();
  });

  it('P1-02: blocks open confirmation when operation query fails after dialog opens', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op1 = makeOperation({ id: 'op-original', number: 1 });

    const getTaskOperation = vi
      .fn()
      .mockResolvedValueOnce({ data: op1, source: 'live' })
      .mockRejectedValue(
        new ApiError({
          kind: 'SERVER_ERROR',
          status: 500,
          code: 'INTERNAL_ERROR',
          message: 'Operation endpoint temporarily unavailable.',
        }),
      );

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation,
      approveTask,
    });

    const { queryClient } = renderTaskDetail(client);

    await user.click(await screen.findByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');

    await queryClient.invalidateQueries({ queryKey: ['task-operation', TASK_ID, 1] });

    await waitFor(() => {
      expect(
        within(dialog).getByText(/no longer available because loading failed/i),
      ).toBeInTheDocument();
    });
    expect(within(dialog).getByRole('button', { name: /^approve file changes$/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
  });

  it('P1-02: blocks open confirmation when operationId changes on refetch', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op1 = makeOperation({ id: 'op-original', number: 1 });
    const opReplaced = makeOperation({ id: 'op-replaced', number: 1 });

    const getTaskOperation = vi
      .fn()
      .mockResolvedValueOnce({ data: op1, source: 'live' })
      .mockResolvedValueOnce({ data: opReplaced, source: 'live' });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation,
      approveTask,
    });

    const { queryClient } = renderTaskDetail(client);

    await user.click(await screen.findByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');

    await queryClient.invalidateQueries({ queryKey: ['task-operation', TASK_ID, 1] });

    await waitFor(() => {
      expect(
        within(dialog).getByText(/replaced by a different operation record/i),
      ).toBeInTheDocument();
    });
    expect(within(dialog).getByRole('button', { name: /^approve file changes$/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
  });

  it('P1-02: blocks open confirmation when task is externally cancelled while dialog is open', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn();
    const initialTask = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const cancelledTask = makeTask({
      status: 'CANCELLED',
      pendingApproval: null,
      allowedActions: { canApprove: false, canReject: false, canCancel: false, canResume: false },
    });

    const getTask = vi
      .fn()
      .mockResolvedValueOnce({ data: initialTask, source: 'live' })
      .mockResolvedValue({ data: cancelledTask, source: 'live' });

    const client = createStubLiveClient({
      getTask,
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: makeOperation({ number: 1 }), source: 'live' }),
      approveTask,
    });

    const { queryClient } = renderTaskDetail(client);

    await user.click(await screen.findByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');

    await queryClient.invalidateQueries({ queryKey: ['task', TASK_ID] });

    await waitFor(() => {
      expect(
        within(dialog).getByText(/no longer waiting for approval \(current state: CANCELLED\)/i),
      ).toBeInTheDocument();
    });
    expect(within(dialog).getByRole('button', { name: /^approve file changes$/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
  });

  it('P1-02: allows valid confirmation after harmless refetch preserving task, operation, and content identity', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op = makeOperation({ number: 1 });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: op, source: 'live' }),
      approveTask,
    });

    const { queryClient } = renderTaskDetail(client);

    await user.click(await screen.findByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');

    // Trigger harmless refetch with identical payload
    await queryClient.invalidateQueries({ queryKey: ['task', TASK_ID] });
    await queryClient.invalidateQueries({ queryKey: ['task-operation', TASK_ID, 1] });

    const confirmBtn = within(dialog).getByRole('button', { name: /^approve file changes$/i });
    expect(confirmBtn).toBeEnabled();
    await user.click(confirmBtn);

    await waitFor(() => {
      expect(approveTask).toHaveBeenCalledWith(TASK_ID, { kind: 'OPERATION', version: 1 });
    });
  });

  it('P2-02: PLAN and CORRECTION panels & dialogs accurately communicate pre-approved command policy without promising prompts for every command', async () => {
    const user = userEvent.setup();
    // 1. PLAN check
    const planTask = makeTask({
      pendingApproval: { kind: 'PLAN', version: 2, requestedAt: '2026-12-22T15:01:10Z' },
    });
    const planClient = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: planTask, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
    });

    const planRender = renderTaskDetail(planClient);
    expect(await screen.findByText(/Pending Plan Approval — Plan v2/i)).toBeInTheDocument();
    expect(screen.queryByText(/every subsequent.*command.*require.*separate/i)).not.toBeInTheDocument();
    expect(screen.getByText(/commands you have already pre-approved/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^approve plan$/i }));
    const planDialog = screen.getByRole('dialog');
    expect(within(planDialog).getByText(/configured authorization policy/i)).toBeInTheDocument();
    expect(within(planDialog).getByText(/pre-approved/i)).toBeInTheDocument();
    planRender.unmount();

    // 2. CORRECTION check
    const corrTask = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 7, requestedAt: '2026-12-22T15:07:31Z' },
    });
    const corrOp = makeOperation({
      number: 7,
      kind: 'CORRECTION',
      files: [],
      diffs: [],
      correction: {
        source: 'VERIFICATION',
        cause: 'Unit tests failed.',
        title: 'Adjust fixture token expiry',
        description: 'Add exp timestamp to fixture.',
        files: ['src/test/LoginTest.java'],
      },
    });
    const corrClient = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: corrTask, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation: vi.fn().mockResolvedValue({ data: corrOp, source: 'live' }),
    });

    renderTaskDetail(corrClient);
    expect(
      await screen.findByText(/Pending Correction Step Approval — Operation #7/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/configured authorization policy, including any commands you have already pre-approved/i),
    ).toBeInTheDocument();
    expect(screen.queryByText(/each command will prompt separately/i)).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^approve correction$/i }));
    const corrDialog = screen.getByRole('dialog');
    expect(
      within(corrDialog).getByText(/configured authorization policy, including any existing pre-approvals/i),
    ).toBeInTheDocument();
  });
});

describe('Task approvals — P2-03 empty diff text with positive line counters', () => {
  it('blocks MODIFY with positive counters (+1/-1) and empty diff, never calls approveTask, and recovers after Reload Operation Details', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const brokenOp = makeOperation({
      number: 1,
      files: [{ action: 'MODIFY', path: 'src/App.java', added: 1, removed: 1 }],
      diffs: [{ path: 'src/App.java', diff: '' }],
    });
    const validOp = makeOperation({
      number: 1,
      files: [{ action: 'MODIFY', path: 'src/App.java', added: 1, removed: 1 }],
      diffs: [{ path: 'src/App.java', diff: '@@ -1,1 +1,1 @@\n-old\n+new\n' }],
    });

    const getTaskOperation = vi
      .fn()
      .mockResolvedValueOnce({ data: brokenOp, source: 'live' })
      .mockResolvedValue({ data: validOp, source: 'live' });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation,
      approveTask,
    });

    renderTaskDetail(client);

    expect(
      await screen.findByText(/Incomplete or Inconsistent Operation Details \(#1\) — Approval Blocked/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/reports line changes \(\+1\/-1\) for "src\/App\.java", but its diff content is empty/i),
    ).toBeInTheDocument();
    expect(screen.queryByText(/empty file/i)).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /approve operation/i })).toBeDisabled();
    expect(screen.getByRole('button', { name: /reject operation/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();

    // Recover via Reload Operation Details
    await user.click(screen.getByRole('button', { name: /reload operation details/i }));
    expect(
      await screen.findByText(/Pending File Changes Approval — Operation #1/i),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: /^approve file changes$/i }));

    await waitFor(() => {
      expect(approveTask).toHaveBeenCalledWith(TASK_ID, { kind: 'OPERATION', version: 1 });
    });
  });

  it('blocks DELETION with removed > 0 and empty diff and never calls approveTask', async () => {
    const approveTask = vi.fn();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 2, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op = makeOperation({
      number: 2,
      kind: 'DELETION',
      files: [{ action: 'DELETE', path: 'src/Legacy.java', added: 0, removed: 10 }],
      diffs: [{ path: 'src/Legacy.java', diff: '' }],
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
      await screen.findByText(/Incomplete or Inconsistent Operation Details \(#2\) — Approval Blocked/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/reports line changes \(\+0\/-10\) for "src\/Legacy\.java", but its diff content is empty/i),
    ).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /approve operation/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
  });

  it('allows legitimate DELETION of an empty file (added=0, removed=0, diff="")', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn().mockResolvedValue({
      data: makeTask({ status: 'EXECUTING', pendingApproval: null }),
      source: 'live',
    });
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 3, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op = makeOperation({
      number: 3,
      kind: 'DELETION',
      files: [{ action: 'DELETE', path: 'src/.gitkeep', added: 0, removed: 0 }],
      diffs: [{ path: 'src/.gitkeep', diff: '' }],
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
      await screen.findByText(/Pending File Deletion Approval — Operation #3/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/No textual diff lines returned for this empty file/i),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^approve file deletion$/i }));
    const dialog = screen.getByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: /^approve file deletion$/i }));

    await waitFor(() => {
      expect(approveTask).toHaveBeenCalledWith(TASK_ID, { kind: 'OPERATION', version: 3 });
    });
  });

  it('blocks entire multi-file CHANGE_SET when one file has whitespace-only diff with positive counters', async () => {
    const approveTask = vi.fn();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 4, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const op = makeOperation({
      number: 4,
      files: [
        { action: 'CREATE', path: 'src/LoginFilter.java', added: 2, removed: 0 },
        { action: 'MODIFY', path: 'src/App.java', added: 3, removed: 2 },
      ],
      diffs: [
        { path: 'src/LoginFilter.java', diff: '@@ -0,0 +1,2 @@\n+class LoginFilter {}\n' },
        { path: 'src/App.java', diff: '   \n\t  ' },
      ],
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
      await screen.findByText(/Incomplete or Inconsistent Operation Details \(#4\) — Approval Blocked/i),
    ).toBeInTheDocument();
    expect(screen.getByText(/src\/App\.java.*diff content is empty/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /approve operation/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
  });

  it('invalidates an open confirmation dialog when a valid operation receives empty diff text for positive counters on refetch', async () => {
    const user = userEvent.setup();
    const approveTask = vi.fn();
    const task = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 1, requestedAt: '2026-12-22T15:03:45Z' },
    });
    const validOp = makeOperation({
      number: 1,
      files: [{ action: 'MODIFY', path: 'src/App.java', added: 1, removed: 1 }],
      diffs: [{ path: 'src/App.java', diff: '@@ -1,1 +1,1 @@\n-old\n+new\n' }],
    });
    const brokenOp = makeOperation({
      number: 1,
      files: [{ action: 'MODIFY', path: 'src/App.java', added: 1, removed: 1 }],
      diffs: [{ path: 'src/App.java', diff: '' }],
    });

    const getTaskOperation = vi
      .fn()
      .mockResolvedValueOnce({ data: validOp, source: 'live' })
      .mockResolvedValue({ data: brokenOp, source: 'live' });

    const client = createStubLiveClient({
      getTask: vi.fn().mockResolvedValue({ data: task, source: 'live' }),
      listTaskActivity: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      getTaskOperation,
      approveTask,
    });

    const { queryClient } = renderTaskDetail(client);

    await user.click(await screen.findByRole('button', { name: /^approve file changes$/i }));
    const dialog = screen.getByRole('dialog');
    expect(within(dialog).getByRole('button', { name: /^approve file changes$/i })).toBeEnabled();

    await queryClient.invalidateQueries({ queryKey: ['task-operation', TASK_ID, 1] });

    await waitFor(() => {
      expect(
        within(dialog).getByText(/Pending approval changed — confirmation blocked/i),
      ).toBeInTheDocument();
      expect(within(dialog).getByText(/diff content is empty/i)).toBeInTheDocument();
    });
    expect(within(dialog).getByRole('button', { name: /^approve file changes$/i })).toBeDisabled();
    expect(approveTask).not.toHaveBeenCalled();
  });
});


