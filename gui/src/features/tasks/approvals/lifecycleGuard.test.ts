import { describe, expect, it } from 'vitest';
import { ApiError } from '@/services/api/errors';
import { DEMO_TASK_DETAILS } from '@/services/mocks/demoFixtures';
import type { TaskDetail } from '@/types/domain';
import {
  captureLifecycleTarget,
  captureWriteNotAllowedContext,
  isTaskSnapshotNewer,
  isUncertainWriteMutationError,
  shouldPreserveCachedTask,
  validateLifecycleAgainstSnapshots,
  validateLifecycleTarget,
  writeContextToLifecycleTarget,
} from './lifecycleGuard';

function makeApprovedTask(overrides: Partial<TaskDetail> = {}): TaskDetail {
  return {
    ...structuredClone(DEMO_TASK_DETAILS['TSK-042']!),
    id: 'task-A',
    projectId: 'proj-A',
    projectName: 'docgen-core',
    status: 'APPROVED',
    pendingApproval: null,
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

const baseWorkspace = {
  routeTaskId: 'task-A',
  baseUrl: 'http://127.0.0.1:7311',
  dataMode: 'live' as const,
};

describe('lifecycleGuard (P1-01 stale write & execution confirmation protection)', () => {
  it('accepts a matching APPROVED task, project, plan version, and workspace context', () => {
    const task = makeApprovedTask();
    const ctx = captureWriteNotAllowedContext(task, baseWorkspace, 'Writes disabled');
    const target = writeContextToLifecycleTarget(ctx);

    expect(validateLifecycleTarget(target, task, baseWorkspace)).toEqual({ valid: true });
  });

  it('rejects when taskId changes in route or loaded task', () => {
    const taskA = makeApprovedTask({ id: 'task-A' });
    const target = captureLifecycleTarget('enableWritesAndExecute', taskA, baseWorkspace);

    expect(
      validateLifecycleTarget(target, taskA, { ...baseWorkspace, routeTaskId: 'task-B' }),
    ).toMatchObject({ valid: false, code: 'ROUTE_TASK_CHANGED' });

    const taskB = makeApprovedTask({ id: 'task-B' });
    expect(validateLifecycleTarget(target, taskB, baseWorkspace)).toMatchObject({
      valid: false,
      code: 'TASK_IDENTITY_MISMATCH',
    });
  });

  it('rejects when projectId changes even with same taskId', () => {
    const task = makeApprovedTask({ projectId: 'proj-A' });
    const target = captureLifecycleTarget('enableWritesAndExecute', task, baseWorkspace);

    const movedTask = makeApprovedTask({ projectId: 'proj-B' });
    expect(validateLifecycleTarget(target, movedTask, baseWorkspace)).toMatchObject({
      valid: false,
      code: 'PROJECT_IDENTITY_MISMATCH',
    });
  });

  it('rejects when baseUrl or dataMode changes', () => {
    const task = makeApprovedTask();
    const target = captureLifecycleTarget('enableWritesAndExecute', task, baseWorkspace);

    expect(
      validateLifecycleTarget(target, task, { ...baseWorkspace, baseUrl: 'http://127.0.0.1:9999' }),
    ).toMatchObject({ valid: false, code: 'WORKSPACE_CHANGED' });

    expect(
      validateLifecycleTarget(target, task, { ...baseWorkspace, dataMode: 'demo' }),
    ).toMatchObject({ valid: false, code: 'WORKSPACE_CHANGED' });
  });

  it('rejects when task is cancelled or leaves APPROVED state', () => {
    const task = makeApprovedTask();
    const target = captureLifecycleTarget('enableWritesAndExecute', task, baseWorkspace);

    const cancelled = makeApprovedTask({
      status: 'CANCELLED',
      allowedActions: { ...task.allowedActions, canExecute: false },
    });
    expect(validateLifecycleTarget(target, cancelled, baseWorkspace)).toMatchObject({
      valid: false,
      code: 'TASK_STATE_CHANGED',
    });
  });

  it('rejects when canExecute flips to false even if status remains APPROVED', () => {
    const task = makeApprovedTask();
    const target = captureLifecycleTarget('execute', task, baseWorkspace);

    const locked = makeApprovedTask({
      allowedActions: { ...task.allowedActions, canExecute: false },
    });
    expect(validateLifecycleTarget(target, locked, baseWorkspace)).toMatchObject({
      valid: false,
      code: 'ACTION_NO_LONGER_ALLOWED',
    });
  });

  it('rejects when the approved plan version changes during confirmation', () => {
    const task = makeApprovedTask();
    const target = captureLifecycleTarget('enableWritesAndExecute', task, baseWorkspace);
    expect(target.planVersion).toBe(2);

    const replacedPlanTask = makeApprovedTask({
      plan: task.plan ? { ...task.plan, version: 3 } : null,
    });
    expect(validateLifecycleTarget(target, replacedPlanTask, baseWorkspace)).toMatchObject({
      valid: false,
      code: 'PLAN_VERSION_CHANGED',
    });
  });

  it('validates replan and debug actions against their respective allowedActions flags', () => {
    const failedTask = makeApprovedTask({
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
    const replanTarget = captureLifecycleTarget('replan', failedTask, baseWorkspace);
    const debugTarget = captureLifecycleTarget('debug', failedTask, baseWorkspace);

    expect(validateLifecycleTarget(replanTarget, failedTask, baseWorkspace)).toEqual({
      valid: true,
    });
    expect(validateLifecycleTarget(debugTarget, failedTask, baseWorkspace)).toEqual({
      valid: true,
    });

    expect(
      validateLifecycleTarget(
        replanTarget,
        { ...failedTask, allowedActions: { ...failedTask.allowedActions, canReplan: false } },
        baseWorkspace,
      ),
    ).toMatchObject({ valid: false, code: 'ACTION_NO_LONGER_ALLOWED' });

    expect(
      validateLifecycleTarget(
        debugTarget,
        { ...failedTask, allowedActions: { ...failedTask.allowedActions, canDebug: false } },
        baseWorkspace,
      ),
    ).toMatchObject({ valid: false, code: 'ACTION_NO_LONGER_ALLOWED' });
  });

  it('orders task snapshots monotonically so terminal states, newer timestamps, and newer plans supersede older responses', () => {
    const approved = makeApprovedTask({ updatedAt: '2026-12-24T12:00:00Z' });
    const cancelledEarlierTs = makeApprovedTask({
      status: 'CANCELLED',
      updatedAt: '2026-12-24T12:00:00Z',
    });
    const newerTs = makeApprovedTask({ updatedAt: '2026-12-24T12:05:00Z' });
    const newerPlan = makeApprovedTask({
      updatedAt: '2026-12-24T12:00:00Z',
      plan: approved.plan ? { ...approved.plan, version: 3 } : null,
    });
    const otherTask = makeApprovedTask({ id: 'task-B', updatedAt: '2026-12-24T13:00:00Z' });

    expect(isTaskSnapshotNewer(cancelledEarlierTs, approved)).toBe(true);
    expect(isTaskSnapshotNewer(approved, cancelledEarlierTs)).toBe(false);
    expect(isTaskSnapshotNewer(newerTs, approved)).toBe(true);
    expect(isTaskSnapshotNewer(approved, newerTs)).toBe(false);
    expect(isTaskSnapshotNewer(newerPlan, approved)).toBe(true);
    expect(isTaskSnapshotNewer(otherTask, approved)).toBe(false);
  });

  it('preserves fresher or invalidating cached task state against stale out-of-order getTask responses (A03)', () => {
    const approved = makeApprovedTask({ updatedAt: '2026-12-24T12:00:00Z' });
    const target = captureLifecycleTarget('enableWritesAndExecute', approved, baseWorkspace);

    const cachedCancelled = makeApprovedTask({
      status: 'CANCELLED',
      updatedAt: '2026-12-24T12:00:00Z',
      allowedActions: { ...approved.allowedActions, canExecute: false },
    });
    const cachedCanExecuteFalse = makeApprovedTask({
      updatedAt: '2026-12-24T12:00:00Z',
      allowedActions: { ...approved.allowedActions, canExecute: false },
    });

    expect(shouldPreserveCachedTask(cachedCancelled, approved, target, baseWorkspace)).toBe(true);
    expect(shouldPreserveCachedTask(cachedCanExecuteFalse, approved, target, baseWorkspace)).toBe(
      true,
    );
    expect(shouldPreserveCachedTask(approved, cachedCancelled, target, baseWorkspace)).toBe(false);

    // Multi-snapshot validation fails closed if ANY observed snapshot invalidates the target
    expect(
      validateLifecycleAgainstSnapshots(target, [cachedCancelled, approved], baseWorkspace),
    ).toMatchObject({ valid: false, code: 'TASK_STATE_CHANGED' });
    expect(
      validateLifecycleAgainstSnapshots(target, [cachedCanExecuteFalse, approved], baseWorkspace),
    ).toMatchObject({ valid: false, code: 'ACTION_NO_LONGER_ALLOWED' });
  });

  it('distinguishes uncertain PATCH communication failures from definitive backend rejections (C07/C08)', () => {
    expect(
      isUncertainWriteMutationError(
        new ApiError({
          kind: 'BACKEND_UNAVAILABLE',
          code: 'TIMEOUT',
          message: 'Timed out',
          retryable: true,
        }),
      ),
    ).toBe(true);
    expect(
      isUncertainWriteMutationError(
        new ApiError({ kind: 'OFFLINE', message: 'Offline', retryable: true }),
      ),
    ).toBe(true);
    expect(
      isUncertainWriteMutationError(
        new ApiError({ kind: 'DEPENDENCY_UNAVAILABLE', status: 503, message: '503' }),
      ),
    ).toBe(true);
    expect(
      isUncertainWriteMutationError(
        new ApiError({ kind: 'SERVER_ERROR', status: 504, message: '504' }),
      ),
    ).toBe(true);
    expect(isUncertainWriteMutationError(new TypeError('Failed to fetch'))).toBe(true);

    // Definitive backend rejections are NOT uncertain
    expect(
      isUncertainWriteMutationError(
        new ApiError({
          kind: 'PERMISSION_DENIED',
          status: 403,
          code: 'FORBIDDEN',
          message: 'Forbidden',
          retryable: false,
        }),
      ),
    ).toBe(false);
    expect(
      isUncertainWriteMutationError(
        new ApiError({
          kind: 'VALIDATION_ERROR',
          status: 400,
          code: 'VALIDATION_FAILED',
          message: 'Bad request',
          retryable: false,
        }),
      ),
    ).toBe(false);
    expect(
      isUncertainWriteMutationError(
        new ApiError({
          kind: 'CONFLICT',
          status: 409,
          code: 'INVALID_STATE',
          message: 'Conflict',
          retryable: false,
        }),
      ),
    ).toBe(false);
  });
});
