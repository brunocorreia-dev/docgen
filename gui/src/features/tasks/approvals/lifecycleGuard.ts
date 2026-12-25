import { isApiError } from '@/services/api/errors';
import type { DataMode, TaskDetail, TaskStatus } from '@/types/domain';
import type { ApprovalWorkspaceContext } from './approvalModel';

export type ProtectedLifecycleAction = 'execute' | 'enableWritesAndExecute' | 'replan' | 'debug';

/**
 * Immutable snapshot of the exact task, project, plan version, and workspace connection
 * presented to the human when opening a lifecycle confirmation dialog or receiving
 * `409 WRITE_NOT_ALLOWED`.
 *
 * Prevents stale confirmations or cross-task/cross-project/cross-workspace mutations
 * (e.g., enabling `repositoryWriteAllowed` after the task was cancelled or changed via SSE).
 */
export interface TaskLifecycleTarget {
  action: ProtectedLifecycleAction;
  taskId: string;
  projectId: string;
  projectName: string;
  taskTitle: string;
  taskStatus: TaskStatus;
  planVersion: number | null;
  baseUrl?: string;
  dataMode?: DataMode;
}

export interface WriteNotAllowedContext {
  taskId: string;
  projectId: string;
  projectName: string;
  taskTitle: string;
  taskStatus: TaskStatus;
  planVersion: number | null;
  baseUrl?: string;
  dataMode?: DataMode;
  errorMessage: string;
}

export type LifecycleValidationResult =
  | { valid: true }
  | { valid: false; code: string; reason: string };

const TERMINAL_TASK_STATUSES: ReadonlySet<TaskStatus> = new Set(['COMPLETED', 'CANCELLED']);

export function captureLifecycleTarget(
  action: ProtectedLifecycleAction,
  task: TaskDetail,
  workspace: ApprovalWorkspaceContext,
): TaskLifecycleTarget {
  return {
    action,
    taskId: task.id,
    projectId: task.projectId,
    projectName: task.projectName,
    taskTitle: task.title,
    taskStatus: task.status,
    planVersion: task.plan?.version ?? null,
    baseUrl: workspace.baseUrl,
    dataMode: workspace.dataMode,
  };
}

export function captureWriteNotAllowedContext(
  task: TaskDetail,
  workspace: ApprovalWorkspaceContext,
  errorMessage: string,
): WriteNotAllowedContext {
  return {
    taskId: task.id,
    projectId: task.projectId,
    projectName: task.projectName,
    taskTitle: task.title,
    taskStatus: task.status,
    planVersion: task.plan?.version ?? null,
    baseUrl: workspace.baseUrl,
    dataMode: workspace.dataMode,
    errorMessage,
  };
}

export function writeContextToLifecycleTarget(
  ctx: WriteNotAllowedContext,
): TaskLifecycleTarget {
  return {
    action: 'enableWritesAndExecute',
    taskId: ctx.taskId,
    projectId: ctx.projectId,
    projectName: ctx.projectName,
    taskTitle: ctx.taskTitle,
    taskStatus: ctx.taskStatus,
    planVersion: ctx.planVersion,
    baseUrl: ctx.baseUrl,
    dataMode: ctx.dataMode,
  };
}

/**
 * Validates that a previously captured lifecycle confirmation target still matches
 * the active route, workspace connection, task identity, project identity, task state,
 * plan version, and Backend-advertised `allowedActions`.
 */
export function validateLifecycleTarget(
  target: TaskLifecycleTarget,
  currentTask: TaskDetail | null,
  workspace: ApprovalWorkspaceContext,
): LifecycleValidationResult {
  if (workspace.baseUrl !== target.baseUrl || workspace.dataMode !== target.dataMode) {
    return {
      valid: false,
      code: 'WORKSPACE_CHANGED',
      reason:
        'The workspace connection or data mode changed since this confirmation opened. Close this dialog and review the current workspace before acting.',
    };
  }

  if (workspace.routeTaskId && workspace.routeTaskId !== target.taskId) {
    return {
      valid: false,
      code: 'ROUTE_TASK_CHANGED',
      reason: `Navigation moved from task ${target.taskId} to ${workspace.routeTaskId}. This confirmation cannot be reused across tasks.`,
    };
  }

  if (!currentTask) {
    return {
      valid: false,
      code: 'TASK_UNAVAILABLE',
      reason:
        'Current task details are no longer available. Reload the task before authorizing this action.',
    };
  }

  if (currentTask.id !== target.taskId) {
    return {
      valid: false,
      code: 'TASK_IDENTITY_MISMATCH',
      reason: `Task context changed from ${target.taskId} to ${currentTask.id}. Confirmation blocked.`,
    };
  }

  if (currentTask.projectId !== target.projectId) {
    return {
      valid: false,
      code: 'PROJECT_IDENTITY_MISMATCH',
      reason: `Project context changed from ${target.projectId} to ${currentTask.projectId}. No project permissions or executions were altered.`,
    };
  }

  if (currentTask.status !== target.taskStatus) {
    return {
      valid: false,
      code: 'TASK_STATE_CHANGED',
      reason: `Task state changed from ${target.taskStatus} to ${currentTask.status}. Review the updated task state before proceeding.`,
    };
  }

  if (target.action === 'execute' || target.action === 'enableWritesAndExecute') {
    if (!currentTask.allowedActions.canExecute) {
      return {
        valid: false,
        code: 'ACTION_NO_LONGER_ALLOWED',
        reason:
          'This task is no longer eligible for execution. No repository write permission or execution request was sent.',
      };
    }

    const currentPlanVersion = currentTask.plan?.version ?? null;
    if (currentPlanVersion !== target.planVersion) {
      return {
        valid: false,
        code: 'PLAN_VERSION_CHANGED',
        reason: `The approved plan changed (expected v${target.planVersion ?? 'none'}, found v${currentPlanVersion ?? 'none'}). Review the new plan before authorizing execution.`,
      };
    }
  } else if (target.action === 'replan') {
    if (!currentTask.allowedActions.canReplan) {
      return {
        valid: false,
        code: 'ACTION_NO_LONGER_ALLOWED',
        reason: 'This task is no longer eligible for replanning.',
      };
    }
  } else if (target.action === 'debug') {
    if (!currentTask.allowedActions.canDebug) {
      return {
        valid: false,
        code: 'ACTION_NO_LONGER_ALLOWED',
        reason: 'This task is no longer eligible for verification debugging.',
      };
    }
  }

  return { valid: true };
}

/**
 * Returns true when `candidate` is strictly newer than `baseline` for the same task
 * (terminal states supersede non-terminal states; otherwise newer `updatedAt` or higher
 * plan version breaks ties). Prevents an older out-of-order `GET /tasks/{id}` response
 * from overwriting a fresher SSE/cache update.
 */
export function isTaskSnapshotNewer(candidate: TaskDetail, baseline: TaskDetail): boolean {
  if (candidate.id !== baseline.id) {
    return false;
  }

  const candidateTerminal = TERMINAL_TASK_STATUSES.has(candidate.status);
  const baselineTerminal = TERMINAL_TASK_STATUSES.has(baseline.status);
  if (candidateTerminal && !baselineTerminal) {
    return true;
  }
  if (baselineTerminal && !candidateTerminal) {
    return false;
  }

  const candidateTs = Date.parse(candidate.updatedAt);
  const baselineTs = Date.parse(baseline.updatedAt);
  if (!Number.isNaN(candidateTs) && !Number.isNaN(baselineTs) && candidateTs !== baselineTs) {
    return candidateTs > baselineTs;
  }

  const candidatePlan = candidate.plan?.version ?? 0;
  const baselinePlan = baseline.plan?.version ?? 0;
  if (candidatePlan !== baselinePlan) {
    return candidatePlan > baselinePlan;
  }

  return false;
}

/**
 * Determines whether an existing cached task snapshot must be preserved instead of being
 * overwritten by a freshly resolved `GET /tasks/{id}` response (e.g., when a newer SSE
 * transition or invalidating cache update arrived while `getTask` was in flight).
 */
export function shouldPreserveCachedTask(
  cachedTask: TaskDetail | null | undefined,
  freshTask: TaskDetail,
  target: TaskLifecycleTarget,
  workspace: ApprovalWorkspaceContext,
): boolean {
  if (!cachedTask || cachedTask.id !== freshTask.id) {
    return false;
  }
  if (isTaskSnapshotNewer(cachedTask, freshTask)) {
    return true;
  }
  if (isTaskSnapshotNewer(freshTask, cachedTask)) {
    return false;
  }
  // Equal timestamps: never let an older/equal-timestamp response resurrect a target
  // that was already invalidated by a concurrent cache/SSE update.
  const cachedCheck = validateLifecycleTarget(target, cachedTask, workspace);
  const freshCheck = validateLifecycleTarget(target, freshTask, workspace);
  return !cachedCheck.valid && freshCheck.valid;
}

/**
 * Validates a lifecycle target across ALL available observed task snapshots (e.g. latest
 * React state, latest TanStack Query cache, and authoritative fresh Backend response).
 * Fails closed as soon as any observed snapshot or the current workspace invalidates the target.
 */
export function validateLifecycleAgainstSnapshots(
  target: TaskLifecycleTarget,
  snapshots: ReadonlyArray<TaskDetail | null | undefined>,
  workspace: ApprovalWorkspaceContext,
): LifecycleValidationResult {
  const presentSnapshots = snapshots.filter((item): item is TaskDetail => Boolean(item));
  if (presentSnapshots.length === 0) {
    return validateLifecycleTarget(target, null, workspace);
  }

  for (const snapshot of presentSnapshots) {
    const result = validateLifecycleTarget(target, snapshot, workspace);
    if (!result.valid) {
      return result;
    }
  }

  return { valid: true };
}

/**
 * Returns true when a PATCH failure leaves the persisted backend state uncertain
 * (network failure, timeout, offline, gateway/server error) rather than a definitive
 * rejection such as 400/401/403/404/409/422.
 */
export function isUncertainWriteMutationError(error: unknown): boolean {
  if (isApiError(error)) {
    if (
      error.kind === 'BACKEND_UNAVAILABLE' ||
      error.kind === 'OFFLINE' ||
      error.kind === 'DEPENDENCY_UNAVAILABLE' ||
      error.kind === 'SERVER_ERROR'
    ) {
      return true;
    }
    if (error.code === 'TIMEOUT' || error.code === 'CONNECTION_REFUSED') {
      return true;
    }
    if (
      error.status === 408 ||
      error.status === 502 ||
      error.status === 503 ||
      error.status === 504
    ) {
      return true;
    }
    return false;
  }

  if (error instanceof TypeError) {
    return true;
  }
  if (error instanceof Error && /timeout|network|fetch/i.test(error.message)) {
    return true;
  }
  return false;
}
