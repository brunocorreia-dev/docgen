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
