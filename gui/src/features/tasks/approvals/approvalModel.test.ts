import { describe, expect, it } from 'vitest';
import type { TaskDetail, TaskOperationDetail } from '@/types/domain';
import {
  evaluateApprovalReadiness,
  getApprovalCopy,
  isApprovalTargetStale,
  type ApprovalWorkspaceContext,
  type OperationQuerySnapshot,
} from './approvalModel';

const TASK_A = '11111111-1111-4111-8111-111111111111';
const TASK_B = '22222222-2222-4222-8222-222222222222';
const EXEC_1 = '5a1d7c3e-8b2f-4e6a-9c0d-1f2e3d4c5b6a';
const EXEC_2 = '6b2e8d4f-9c3a-4f7b-8d1e-2a3f4e5d6c7b';

const WS_CTX: ApprovalWorkspaceContext = {
  routeTaskId: TASK_A,
  baseUrl: '',
  dataMode: 'live',
};

function makeTask(overrides: Partial<TaskDetail> = {}): TaskDetail {
  return {
    id: TASK_A,
    projectId: 'proj-1',
    projectName: 'docgen-core',
    title: 'Harden login filter',
    model: 'qwen3:8b',
    status: 'WAITING_APPROVAL',
    activeAgent: 'Executor',
    createdAt: '2026-12-22T15:00:00Z',
    updatedAt: '2026-12-22T15:04:00Z',
    objective: 'Validate token expiry.',
    context: 'Managed by DocGen.',
    pendingApproval: {
      kind: 'OPERATION',
      version: 1,
      requestedAt: '2026-12-22T15:03:45Z',
    },
    progress: { completedSteps: 0, totalSteps: 2, currentStep: 'Step 1' },
    failure: null,
    plan: {
      version: 1,
      summary: 'Add filter and tests.',
      approach: 'Plan v1 — 2 step(s).',
      generatedBy: 'Planner',
      generatedAt: '2026-12-22T15:01:00Z',
    },
    acceptanceCriteria: [],
    steps: [
      {
        id: 'step-1',
        order: 1,
        origin: 'PLAN',
        title: 'Add filter',
        description: 'Validate token expiry.',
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
    allowedActions: { canApprove: true, canReject: true, canCancel: true, canResume: false },
    ...overrides,
  };
}

function makeOp(overrides: Partial<TaskOperationDetail> = {}): TaskOperationDetail {
  return {
    id: 'op-a-1',
    taskId: TASK_A,
    executionId: EXEC_1,
    number: 1,
    stepIndex: 1,
    kind: 'CHANGE_SET',
    status: 'WAITING_APPROVAL',
    summary: 'Updates LoginFilter and App',
    warnings: [],
    files: [{ action: 'MODIFY', path: 'src/App.java', added: 2, removed: 1 }],
    command: null,
    correction: null,
    comment: null,
    createdAt: '2026-12-22T15:03:44Z',
    decidedAt: null,
    finishedAt: null,
    diffs: [{ path: 'src/App.java', diff: '@@ -1,1 +1,2 @@\n-old\n+new\n+check();\n' }],
    output: null,
    outputCut: false,
    ...overrides,
  };
}

function loadedOp(op: TaskOperationDetail | null): OperationQuerySnapshot {
  return { isPending: false, isError: false, error: null, operation: op };
}

describe('approvalModel — P1-01 file/diff integrity and fail-closed validation', () => {
  it('1. accepts a valid single-file CHANGE_SET with matching diff', () => {
    const res = evaluateApprovalReadiness(makeTask(), loadedOp(makeOp()), WS_CTX);
    expect(res.status).toBe('READY');
  });

  it('2. accepts a valid multi-file CHANGE_SET with matching ordered diffs', () => {
    const op = makeOp({
      files: [
        { action: 'CREATE', path: 'src/LoginFilter.java', added: 10, removed: 0 },
        { action: 'MODIFY', path: 'src/App.java', added: 2, removed: 1 },
      ],
      diffs: [
        { path: 'src/LoginFilter.java', diff: '@@ -0,0 +1,1 @@\n+class LoginFilter {}\n' },
        { path: 'src/App.java', diff: '@@ -1,1 +1,2 @@\n-old\n+new\n' },
      ],
    });
    const res = evaluateApprovalReadiness(makeTask(), loadedOp(op), WS_CTX);
    expect(res.status).toBe('READY');
  });

  it('3. blocks CHANGE_SET when diffs array is empty or missing', () => {
    const emptyDiffs = evaluateApprovalReadiness(
      makeTask(),
      loadedOp(makeOp({ diffs: [] })),
      WS_CTX,
    );
    expect(emptyDiffs.status).toBe('INCONSISTENT_OPERATION');

    const missingDiffs = evaluateApprovalReadiness(
      makeTask(),
      loadedOp(makeOp({ diffs: undefined as unknown as TaskOperationDetail['diffs'] })),
      WS_CTX,
    );
    expect(missingDiffs.status).toBe('INCONSISTENT_OPERATION');
  });

  it('4. blocks CHANGE_SET when fewer diffs than files are returned', () => {
    const op = makeOp({
      files: [
        { action: 'CREATE', path: 'src/A.java', added: 5, removed: 0 },
        { action: 'MODIFY', path: 'src/B.java', added: 1, removed: 1 },
      ],
      diffs: [{ path: 'src/A.java', diff: '@@ -0,0 +1,1 @@\n+a\n' }],
    });
    const res = evaluateApprovalReadiness(makeTask(), loadedOp(op), WS_CTX);
    expect(res.status).toBe('INCONSISTENT_OPERATION');
  });

  it('5. blocks CHANGE_SET when more diffs than files are returned', () => {
    const op = makeOp({
      files: [{ action: 'MODIFY', path: 'src/A.java', added: 1, removed: 1 }],
      diffs: [
        { path: 'src/A.java', diff: '@@ -1,1 +1,1 @@\n-old\n+new\n' },
        { path: 'src/Extra.java', diff: '@@ -1,1 +1,1 @@\n-x\n+y\n' },
      ],
    });
    const res = evaluateApprovalReadiness(makeTask(), loadedOp(op), WS_CTX);
    expect(res.status).toBe('INCONSISTENT_OPERATION');
  });

  it('6. blocks CHANGE_SET when diff path does not match the affected file', () => {
    const op = makeOp({
      files: [{ action: 'MODIFY', path: 'src/App.java', added: 1, removed: 1 }],
      diffs: [{ path: 'src/OtherFile.java', diff: '@@ -1,1 +1,1 @@\n-old\n+new\n' }],
    });
    const res = evaluateApprovalReadiness(makeTask(), loadedOp(op), WS_CTX);
    expect(res.status).toBe('INCONSISTENT_OPERATION');
  });

  it('7. blocks CHANGE_SET when diffs are in a different order than files[]', () => {
    const op = makeOp({
      files: [
        { action: 'CREATE', path: 'src/First.java', added: 1, removed: 0 },
        { action: 'MODIFY', path: 'src/Second.java', added: 1, removed: 1 },
      ],
      diffs: [
        { path: 'src/Second.java', diff: '@@ -1,1 +1,1 @@\n-old\n+new\n' },
        { path: 'src/First.java', diff: '@@ -0,0 +1,1 @@\n+first\n' },
      ],
    });
    const res = evaluateApprovalReadiness(makeTask(), loadedOp(op), WS_CTX);
    expect(res.status).toBe('INCONSISTENT_OPERATION');
  });

  it('8-9. accepts valid DELETION with matching diff and blocks DELETION missing diffs', () => {
    const validDeletion = makeOp({
      kind: 'DELETION',
      files: [{ action: 'DELETE', path: 'src/Legacy.java', added: 0, removed: 12 }],
      diffs: [{ path: 'src/Legacy.java', diff: '@@ -1,2 +0,0 @@\n-old1\n-old2\n' }],
    });
    expect(evaluateApprovalReadiness(makeTask(), loadedOp(validDeletion), WS_CTX).status).toBe(
      'READY',
    );

    const missingDeletionDiff = makeOp({
      kind: 'DELETION',
      files: [{ action: 'DELETE', path: 'src/Legacy.java', added: 0, removed: 12 }],
      diffs: [],
    });
    expect(
      evaluateApprovalReadiness(makeTask(), loadedOp(missingDeletionDiff), WS_CTX).status,
    ).toBe('INCONSISTENT_OPERATION');
  });

  it('10. accepts a legitimate empty file with a valid empty-string diff entry', () => {
    const emptyFileOp = makeOp({
      files: [{ action: 'CREATE', path: 'src/.gitkeep', added: 0, removed: 0 }],
      diffs: [{ path: 'src/.gitkeep', diff: '' }],
    });
    const res = evaluateApprovalReadiness(makeTask(), loadedOp(emptyFileOp), WS_CTX);
    expect(res.status).toBe('READY');
  });

  it('11. blocks contradictory file actions (DELETE inside CHANGE_SET or MODIFY inside DELETION)', () => {
    const deleteInChangeSet = makeOp({
      kind: 'CHANGE_SET',
      files: [{ action: 'DELETE', path: 'src/Secret.java', added: 0, removed: 10 }],
      diffs: [{ path: 'src/Secret.java', diff: '@@ -1,1 +0,0 @@\n-x\n' }],
    });
    expect(
      evaluateApprovalReadiness(makeTask(), loadedOp(deleteInChangeSet), WS_CTX).status,
    ).toBe('INCONSISTENT_OPERATION');

    const modifyInDeletion = makeOp({
      kind: 'DELETION',
      files: [{ action: 'MODIFY', path: 'src/App.java', added: 1, removed: 1 }],
      diffs: [{ path: 'src/App.java', diff: '@@ -1,1 +1,1 @@\n-a\n+b\n' }],
    });
    expect(evaluateApprovalReadiness(makeTask(), loadedOp(modifyInDeletion), WS_CTX).status).toBe(
      'INCONSISTENT_OPERATION',
    );
  });

  it('12. marks an open confirmation stale if diffs become invalid during confirmation', () => {
    const task = makeTask();
    const valid = makeOp();
    const initial = evaluateApprovalReadiness(task, loadedOp(valid), WS_CTX);
    expect(initial.status).toBe('READY');
    if (initial.status !== 'READY') return;

    const corrupted = makeOp({ diffs: [] });
    const check = isApprovalTargetStale(initial.target, task, loadedOp(corrupted), WS_CTX);
    expect(check.stale).toBe(true);
  });
});

describe('approvalModel — P1-02 full task, operation, execution, and workspace identity', () => {
  it('1. invalidates PLAN confirmation when task changes from Task A to Task B with identical plan version', () => {
    const taskA = makeTask({
      id: TASK_A,
      pendingApproval: { kind: 'PLAN', version: 1, requestedAt: '2026-12-22T15:01:00Z' },
    });
    const initial = evaluateApprovalReadiness(taskA, loadedOp(null), {
      routeTaskId: TASK_A,
      baseUrl: '',
      dataMode: 'live',
    });
    expect(initial.status).toBe('READY');
    if (initial.status !== 'READY') return;

    const taskB = makeTask({
      id: TASK_B,
      pendingApproval: { kind: 'PLAN', version: 1, requestedAt: '2026-12-22T15:01:00Z' },
    });
    const check = isApprovalTargetStale(initial.target, taskB, loadedOp(null), {
      routeTaskId: TASK_B,
      baseUrl: '',
      dataMode: 'live',
    });
    expect(check.stale).toBe(true);
  });

  it('2. invalidates OPERATION confirmation when task changes from Task A to Task B with same operation number and kind', () => {
    const taskA = makeTask({ id: TASK_A });
    const opA = makeOp({ id: 'op-a-1', taskId: TASK_A, number: 1 });
    const initial = evaluateApprovalReadiness(taskA, loadedOp(opA), WS_CTX);
    expect(initial.status).toBe('READY');
    if (initial.status !== 'READY') return;

    const taskB = makeTask({ id: TASK_B });
    const opB = makeOp({ id: 'op-b-1', taskId: TASK_B, number: 1 });
    const check = isApprovalTargetStale(initial.target, taskB, loadedOp(opB), {
      routeTaskId: TASK_B,
      baseUrl: '',
      dataMode: 'live',
    });
    expect(check.stale).toBe(true);
  });

  it('3. invalidates OPERATION confirmation when operationId changes despite same number and kind', () => {
    const task = makeTask();
    const initial = evaluateApprovalReadiness(task, loadedOp(makeOp({ id: 'op-v1' })), WS_CTX);
    expect(initial.status).toBe('READY');
    if (initial.status !== 'READY') return;

    const check = isApprovalTargetStale(
      initial.target,
      task,
      loadedOp(makeOp({ id: 'op-v2' })),
      WS_CTX,
    );
    expect(check.stale).toBe(true);
  });

  it('4. invalidates PLAN confirmation when plan version changes during confirmation', () => {
    const taskV1 = makeTask({
      pendingApproval: { kind: 'PLAN', version: 1, requestedAt: '2026-12-22T15:01:00Z' },
      plan: {
        version: 1,
        summary: 'Plan v1',
        approach: 'v1',
        generatedBy: 'Planner',
        generatedAt: '2026-12-22T15:01:00Z',
      },
    });
    const initial = evaluateApprovalReadiness(taskV1, loadedOp(null), WS_CTX);
    expect(initial.status).toBe('READY');
    if (initial.status !== 'READY') return;

    const taskV2 = makeTask({
      pendingApproval: { kind: 'PLAN', version: 2, requestedAt: '2026-12-22T15:02:00Z' },
      plan: {
        version: 2,
        summary: 'Plan v2',
        approach: 'v2',
        generatedBy: 'Planner',
        generatedAt: '2026-12-22T15:02:00Z',
      },
    });
    expect(isApprovalTargetStale(initial.target, taskV2, loadedOp(null), WS_CTX).stale).toBe(true);
  });

  it('5-7. invalidates OPERATION confirmation on operation number, kind, or executionId change', () => {
    const task = makeTask();
    const initial = evaluateApprovalReadiness(task, loadedOp(makeOp()), WS_CTX);
    expect(initial.status).toBe('READY');
    if (initial.status !== 'READY') return;

    // Number change
    const taskNum2 = makeTask({
      pendingApproval: { kind: 'OPERATION', version: 2, requestedAt: '2026-12-22T15:05:00Z' },
    });
    expect(
      isApprovalTargetStale(initial.target, taskNum2, loadedOp(makeOp({ number: 2 })), WS_CTX)
        .stale,
    ).toBe(true);

    // Kind change
    const cmdOp = makeOp({
      kind: 'COMMAND',
      files: [],
      diffs: [],
      command: {
        name: 'test',
        line: ['./mvnw', 'test'],
        timeoutSeconds: 600,
        preapproved: false,
        outcome: null,
        exitCode: null,
        durationMillis: null,
      },
    });
    expect(isApprovalTargetStale(initial.target, task, loadedOp(cmdOp), WS_CTX).stale).toBe(true);

    // Execution ID change
    const otherExecOp = makeOp({ executionId: EXEC_2 });
    expect(isApprovalTargetStale(initial.target, task, loadedOp(otherExecOp), WS_CTX).stale).toBe(
      true,
    );
  });

  it('8-11. invalidates confirmation when operation details disappear, query errors, task cancels, or workspace changes', () => {
    const task = makeTask();
    const initial = evaluateApprovalReadiness(task, loadedOp(makeOp()), WS_CTX);
    expect(initial.status).toBe('READY');
    if (initial.status !== 'READY') return;

    // 8. Operation details disappear
    expect(isApprovalTargetStale(initial.target, task, loadedOp(null), WS_CTX).stale).toBe(true);

    // 9. Query fails after dialog opened
    expect(
      isApprovalTargetStale(
        initial.target,
        task,
        { isPending: false, isError: true, error: new Error('network'), operation: null },
        WS_CTX,
      ).stale,
    ).toBe(true);

    // 11. External cancellation
    expect(
      isApprovalTargetStale(
        initial.target,
        makeTask({ status: 'CANCELLED', pendingApproval: null }),
        loadedOp(makeOp()),
        WS_CTX,
      ).stale,
    ).toBe(true);

    // Workspace connection switch
    expect(
      isApprovalTargetStale(initial.target, task, loadedOp(makeOp()), {
        routeTaskId: TASK_A,
        baseUrl: 'http://127.0.0.1:9999',
        dataMode: 'live',
      }).stale,
    ).toBe(true);
  });

  it('13. keeps confirmation valid on harmless background refresh that preserves identity and authorized content', () => {
    const task = makeTask({ updatedAt: '2026-12-22T15:04:00Z' });
    const op = makeOp();
    const initial = evaluateApprovalReadiness(task, loadedOp(op), WS_CTX);
    expect(initial.status).toBe('READY');
    if (initial.status !== 'READY') return;

    const refreshedTask = makeTask({ updatedAt: '2026-12-22T15:04:30Z' });
    const refreshedOp = makeOp();
    expect(
      isApprovalTargetStale(initial.target, refreshedTask, loadedOp(refreshedOp), WS_CTX).stale,
    ).toBe(false);
  });
});

describe('approvalModel — P2-02 accurate communication for pre-approved commands', () => {
  it('informs users about configured command authorization policy including pre-approvals for PLAN and CORRECTION', () => {
    const planTask = makeTask({
      pendingApproval: { kind: 'PLAN', version: 1, requestedAt: '2026-12-22T15:01:00Z' },
    });
    const planReady = evaluateApprovalReadiness(planTask, loadedOp(null), WS_CTX);
    expect(planReady.status).toBe('READY');
    if (planReady.status === 'READY') {
      const planCopy = getApprovalCopy(planReady.target);
      expect(planCopy.approveDialogDescription).toMatch(/pre-approved/i);
      expect(planCopy.approveDialogDescription).toMatch(/authorization policy/i);
      expect(planCopy.approveDialogDescription).not.toMatch(
        /commands.*will still require separate approval/i,
      );
    }

    const corrOp = makeOp({
      kind: 'CORRECTION',
      files: [],
      diffs: [],
      correction: {
        source: 'VERIFICATION',
        cause: 'Tests failed.',
        title: 'Fix test token',
        description: 'Add exp claim to test token.',
        files: ['src/test/LoginTest.java'],
      },
    });
    const corrReady = evaluateApprovalReadiness(makeTask(), loadedOp(corrOp), WS_CTX);
    expect(corrReady.status).toBe('READY');
    if (corrReady.status === 'READY') {
      const corrCopy = getApprovalCopy(corrReady.target);
      expect(corrCopy.approveDialogDescription).toMatch(/pre-approval/i);
      expect(corrCopy.approveDialogDescription).toMatch(/authorization policy/i);
      expect(corrCopy.approveDialogDescription).not.toMatch(
        /command.*will still require separate approval/i,
      );
    }
  });
});
