import {
  isSupportedOperationKind,
  type DataMode,
  type SupportedOperationKind,
  type TaskDetail,
  type TaskOperationDetail,
} from '@/types/domain';

export interface ApprovalWorkspaceContext {
  routeTaskId?: string;
  baseUrl?: string;
  dataMode?: DataMode;
}

/**
 * Immutable snapshot of the exact item the user reviewed and is deciding on.
 * Captures full identity (taskId, workspace connection, plan version or operationId +
 * executionId + number + kind + non-secret content digest) so SSE updates, refetches,
 * or route changes can never silently reuse an open confirmation for another item.
 */
export type ApprovalTarget =
  | {
      kind: 'PLAN';
      taskId: string;
      version: number;
      planSummary: string;
      stepCount: number;
      baseUrl: string;
      dataMode: DataMode;
    }
  | {
      kind: 'OPERATION';
      taskId: string;
      operationId: string;
      executionId: string;
      version: number;
      operationKind: SupportedOperationKind;
      operation: TaskOperationDetail;
      contentFingerprint: string;
      baseUrl: string;
      dataMode: DataMode;
    };

export interface OperationQuerySnapshot {
  isPending: boolean;
  isError: boolean;
  error: unknown;
  operation: TaskOperationDetail | null;
}

/**
 * Fail-closed readiness state for a task's pending human decision.
 * Only `READY` allows sending an approval or rejection decision to the Backend.
 */
export type ApprovalReadiness =
  | { status: 'NONE' }
  | { status: 'MISSING_METADATA'; reason: string }
  | { status: 'LOADING_OPERATION'; version: number }
  | { status: 'OPERATION_LOAD_FAILED'; version: number; error: unknown }
  | {
      status: 'OPERATION_MISMATCH';
      expectedVersion: number;
      loadedNumber: number;
      loadedStatus: string;
      reason: string;
    }
  | {
      status: 'INCONSISTENT_OPERATION';
      version: number;
      operationKind: SupportedOperationKind;
      reason: string;
    }
  | {
      status: 'UNSUPPORTED_OPERATION';
      version: number;
      operationKind: string;
      reason: string;
      operation: TaskOperationDetail;
    }
  | { status: 'READY'; target: ApprovalTarget };

export interface ApprovalActionCopy {
  approveButtonLabel: string;
  rejectButtonLabel: string;
  approveDialogTitle: string;
  approveDialogDescription: string;
  approveConfirmLabel: string;
  approveDestructive: boolean;
  rejectDialogTitle: string;
  rejectDialogDescription: string;
  rejectConfirmLabel: string;
  rejectPlaceholder: string;
  rejectCommentRequiredError: string;
  targetBadgeLabel: string;
}

const DEFAULT_BASE_URL = '';
const DEFAULT_DATA_MODE: DataMode = 'live';

/**
 * Computes a deterministic, non-reversible in-memory 64-bit FNV-1a hex digest of an
 * operation's authorized payload so drift detection catches silent content mutations
 * without ever exposing, logging, or persisting raw file/diff contents.
 */
export function computeOperationContentFingerprint(op: TaskOperationDetail): string {
  const canonical = JSON.stringify({
    id: op.id,
    taskId: op.taskId,
    executionId: op.executionId,
    number: op.number,
    stepIndex: op.stepIndex,
    kind: op.kind,
    warnings: op.warnings,
    files: op.files.map((f) => [f.action, f.path, f.added, f.removed]),
    diffs: Array.isArray(op.diffs) ? op.diffs.map((d) => [d.path, d.diff]) : null,
    command: op.command
      ? [op.command.name, op.command.line, op.command.timeoutSeconds, op.command.preapproved]
      : null,
    correction: op.correction
      ? [
          op.correction.source,
          op.correction.cause,
          op.correction.title,
          op.correction.description,
          op.correction.files,
        ]
      : null,
  });

  let h1 = 0x811c9dc5;
  let h2 = 0x9e3779b9;
  for (let i = 0; i < canonical.length; i += 1) {
    const ch = canonical.charCodeAt(i);
    h1 ^= ch;
    h1 = Math.imul(h1, 0x01000193);
    h2 ^= ch + (i & 0xff);
    h2 = Math.imul(h2, 0x85ebca6b);
  }
  return `${(h1 >>> 0).toString(16).padStart(8, '0')}${(h2 >>> 0).toString(16).padStart(8, '0')}`;
}

/**
 * Validates strict contract integrity between `Operation.kind`, `files[]`, and
 * `OperationDetail.diffs[]` (OpenAPI 0.6.0-draft / 0.7.0-draft, D-48):
 * - `CHANGE_SET` only creates/modifies files (`CREATE` | `MODIFY`); `DELETE` must be standalone.
 * - `DELETION` only deletes files (`DELETE`).
 * - `diffs[]` must exist, contain one entry per item in `files[]`, in the exact same order,
 *   with matching `path` and string `diff`.
 * - Empty or whitespace-only `diff` text is permitted only when `added === 0 && removed === 0`
 *   (legitimate empty file creation or deletion). Any positive line counter requires non-empty
 *   unified diff content so the user can review the actual changes before authorizing.
 *
 * Returns a safe, non-sensitive explanation string when invalid, or `null` when valid.
 */
export function validateFileOperationIntegrity(op: TaskOperationDetail): string | null {
  if (op.kind !== 'CHANGE_SET' && op.kind !== 'DELETION') {
    return null;
  }

  const label = op.kind === 'DELETION' ? 'File deletion' : 'File change';

  if (!Array.isArray(op.files) || op.files.length === 0) {
    return `${label} Operation #${op.number} did not list any affected files to inspect. Approval is blocked until complete operation details are available.`;
  }

  if (op.kind === 'CHANGE_SET') {
    const contradictory = op.files.find((f) => f.action !== 'CREATE' && f.action !== 'MODIFY');
    if (contradictory) {
      return `Operation #${op.number} is marked CHANGE_SET, but lists file "${contradictory.path}" with action ${contradictory.action}. Under the DocGen contract, file deletions must be requested separately as DELETION.`;
    }
  } else {
    const contradictory = op.files.find((f) => f.action !== 'DELETE');
    if (contradictory) {
      return `Operation #${op.number} is marked DELETION, but lists file "${contradictory.path}" with action ${contradictory.action}. Approval is blocked due to contradictory operation data.`;
    }
  }

  if (!Array.isArray(op.diffs)) {
    return `${label} Operation #${op.number} is missing the required diffs collection from the Backend. Approval is blocked so you do not authorize unseen file changes.`;
  }

  if (op.diffs.length === 0) {
    return `${label} Operation #${op.number} affects ${op.files.length} file(s), but the Backend returned no diff entries to review. Reload the operation before deciding.`;
  }

  if (op.diffs.length !== op.files.length) {
    return `${label} Operation #${op.number} has ${op.files.length} affected file(s), but received ${op.diffs.length} diff entry/entries. Every listed file must have a matching diff entry before approval is allowed.`;
  }

  for (let i = 0; i < op.files.length; i += 1) {
    const expectedFile = op.files[i]!;
    const diffEntry = op.diffs[i];
    if (
      !diffEntry ||
      typeof diffEntry.path !== 'string' ||
      typeof diffEntry.diff !== 'string'
    ) {
      return `${label} Operation #${op.number} has an incomplete diff entry at position #${i + 1} for "${expectedFile.path}". Approval is blocked until complete diffs are available.`;
    }
    if (diffEntry.path !== expectedFile.path) {
      return `${label} Operation #${op.number} has mismatched diff ordering or paths: entry #${i + 1} is for "${diffEntry.path}" instead of expected file "${expectedFile.path}". Reload the operation before deciding.`;
    }
    if (
      (expectedFile.added > 0 || expectedFile.removed > 0) &&
      diffEntry.diff.trim().length === 0
    ) {
      return `${label} Operation #${op.number} reports line changes (+${expectedFile.added}/-${expectedFile.removed}) for "${expectedFile.path}", but its diff content is empty and cannot be reviewed. Reload the operation before deciding.`;
    }
  }

  return null;
}

/**
 * Evaluates whether the current task has complete, verified, and visually supported
 * approval context. Fails closed whenever metadata is absent, operation details fail
 * to load, file/diff correspondence breaks, versions diverge, or the operation kind
 * lacks dedicated UI support.
 */
export function evaluateApprovalReadiness(
  task: TaskDetail,
  operationState: OperationQuerySnapshot,
  workspaceContext?: ApprovalWorkspaceContext,
): ApprovalReadiness {
  if (task.status !== 'WAITING_APPROVAL') {
    return { status: 'NONE' };
  }

  if (workspaceContext?.routeTaskId && workspaceContext.routeTaskId !== task.id) {
    return {
      status: 'MISSING_METADATA',
      reason: `Loaded task (${task.id}) does not match the active route (${workspaceContext.routeTaskId}). Reload before deciding.`,
    };
  }

  const baseUrl = workspaceContext?.baseUrl ?? DEFAULT_BASE_URL;
  const dataMode = workspaceContext?.dataMode ?? DEFAULT_DATA_MODE;

  const pending = task.pendingApproval;
  if (!pending || !Number.isInteger(pending.version) || pending.version < 1) {
    return {
      status: 'MISSING_METADATA',
      reason:
        'Task is in WAITING_APPROVAL, but the Backend did not provide valid pendingApproval metadata (kind and version). Decisions are blocked to avoid sending a guessed payload.',
    };
  }

  if (pending.kind === 'PLAN') {
    if (!task.plan || !Number.isInteger(task.plan.version) || (task.plan.version ?? 0) < 1) {
      return {
        status: 'MISSING_METADATA',
        reason: `Plan approval is pending (v${pending.version}), but the corresponding plan details or version are missing. Reload the task before deciding.`,
      };
    }
    if (task.plan.version !== pending.version) {
      return {
        status: 'MISSING_METADATA',
        reason: `Loaded plan version (v${task.plan.version}) does not match pending approval version (v${pending.version}). Reload to review the exact version before deciding.`,
      };
    }
    return {
      status: 'READY',
      target: {
        kind: 'PLAN',
        taskId: task.id,
        version: task.plan.version,
        planSummary: task.plan.summary,
        stepCount: task.steps.length,
        baseUrl,
        dataMode,
      },
    };
  }

  // OPERATION approval — must fetch and validate GET /api/v1/tasks/{taskId}/operations/{number}
  const expectedVersion = pending.version;
  if (operationState.isPending) {
    return { status: 'LOADING_OPERATION', version: expectedVersion };
  }
  if (operationState.isError) {
    return {
      status: 'OPERATION_LOAD_FAILED',
      version: expectedVersion,
      error: operationState.error,
    };
  }

  const op = operationState.operation;
  if (!op) {
    return {
      status: 'OPERATION_LOAD_FAILED',
      version: expectedVersion,
      error: new Error(`Operation #${expectedVersion} details were not returned by the Backend.`),
    };
  }

  if (!op.id?.trim() || !op.executionId?.trim()) {
    return {
      status: 'MISSING_METADATA',
      reason: `Operation #${expectedVersion} is missing its operation or execution identifier from the Backend. Decisions are blocked until complete metadata is available.`,
    };
  }

  if (op.taskId !== task.id || op.number !== expectedVersion) {
    return {
      status: 'OPERATION_MISMATCH',
      expectedVersion,
      loadedNumber: op.number,
      loadedStatus: op.status,
      reason: `Loaded operation (#${op.number} for task ${op.taskId}) does not match the pending approval (Operation #${expectedVersion} for task ${task.id}). Reload before deciding.`,
    };
  }

  if (op.status !== 'WAITING_APPROVAL') {
    return {
      status: 'OPERATION_MISMATCH',
      expectedVersion,
      loadedNumber: op.number,
      loadedStatus: op.status,
      reason: `Operation #${op.number} is currently in state ${op.status} instead of WAITING_APPROVAL. Refresh the task to view the latest pending item.`,
    };
  }

  if (!isSupportedOperationKind(op.kind)) {
    return {
      status: 'UNSUPPORTED_OPERATION',
      version: op.number,
      operationKind: op.kind,
      reason: `Operation kind "${op.kind}" does not have explicit visual review support in this GUI yet. Decisions are blocked so you do not authorize unseen actions; inspect and decide via the DocGen CLI.`,
      operation: op,
    };
  }

  if (op.kind === 'CHANGE_SET' || op.kind === 'DELETION') {
    const fileError = validateFileOperationIntegrity(op);
    if (fileError) {
      return {
        status: 'INCONSISTENT_OPERATION',
        version: op.number,
        operationKind: op.kind,
        reason: fileError,
      };
    }
  }

  if (op.kind === 'COMMAND' && (!op.command || op.command.line.length === 0)) {
    return {
      status: 'MISSING_METADATA',
      reason: `Command Operation #${op.number} is missing the declared command line details from the Backend. Decisions are blocked so you do not authorize an unknown command.`,
    };
  }

  if (
    op.kind === 'CORRECTION' &&
    (!op.correction ||
      (op.correction.source !== 'VERIFICATION' && op.correction.source !== 'REVIEW') ||
      !op.correction.title.trim() ||
      !op.correction.cause.trim() ||
      !op.correction.description.trim())
  ) {
    return {
      status: 'MISSING_METADATA',
      reason: `Correction Operation #${op.number} is missing required source, cause, title, or description details from the Backend. Decisions are blocked until complete details are available.`,
    };
  }

  return {
    status: 'READY',
    target: {
      kind: 'OPERATION',
      taskId: task.id,
      operationId: op.id,
      executionId: op.executionId,
      version: op.number,
      operationKind: op.kind,
      operation: op,
      contentFingerprint: computeOperationContentFingerprint(op),
      baseUrl,
      dataMode,
    },
  };
}

/**
 * Checks whether a captured dialog target still matches the live task, operation,
 * route, and workspace state. Reuses `evaluateApprovalReadiness()` so every integrity
 * invariant (including file/diff completeness and operation availability) is enforced
 * consistently while the dialog is open and immediately before submission.
 */
export function isApprovalTargetStale(
  captured: ApprovalTarget,
  currentTask: TaskDetail | null,
  currentOperationState: OperationQuerySnapshot,
  workspaceContext?: ApprovalWorkspaceContext,
): { stale: false } | { stale: true; reason: string } {
  const currentBaseUrl = workspaceContext?.baseUrl ?? DEFAULT_BASE_URL;
  const currentDataMode = workspaceContext?.dataMode ?? DEFAULT_DATA_MODE;

  if (currentBaseUrl !== captured.baseUrl || currentDataMode !== captured.dataMode) {
    return {
      stale: true,
      reason:
        'The workspace Backend connection or data mode changed while this dialog was open. Close this dialog and review the item in the current workspace before deciding.',
    };
  }

  if (workspaceContext?.routeTaskId && workspaceContext.routeTaskId !== captured.taskId) {
    return {
      stale: true,
      reason: `Navigation changed from task ${captured.taskId} to task ${workspaceContext.routeTaskId} while this dialog was open. Close this dialog and review the current task before deciding.`,
    };
  }

  if (!currentTask) {
    return {
      stale: true,
      reason: `Task ${captured.taskId} details are no longer loaded. Close this dialog and reload before deciding.`,
    };
  }

  if (currentTask.id !== captured.taskId) {
    return {
      stale: true,
      reason: `The active task changed from ${captured.taskId} to ${currentTask.id} while this dialog was open. Close this dialog and review the current task before deciding.`,
    };
  }

  if (currentTask.status !== 'WAITING_APPROVAL') {
    return {
      stale: true,
      reason: `Task ${captured.taskId} is no longer waiting for approval (current state: ${currentTask.status}). Close this dialog to view the latest state.`,
    };
  }

  const currentReadiness = evaluateApprovalReadiness(
    currentTask,
    currentOperationState,
    workspaceContext,
  );

  if (currentReadiness.status !== 'READY') {
    switch (currentReadiness.status) {
      case 'LOADING_OPERATION':
        return {
          stale: true,
          reason: `Operation #${currentReadiness.version} details are currently reloading. Wait for details to finish loading and review them before confirming.`,
        };
      case 'OPERATION_LOAD_FAILED':
        return {
          stale: true,
          reason: `Details for Operation #${currentReadiness.version} are no longer available because loading failed. Close this dialog and reload the operation before deciding.`,
        };
      case 'INCONSISTENT_OPERATION':
      case 'OPERATION_MISMATCH':
      case 'MISSING_METADATA':
      case 'UNSUPPORTED_OPERATION':
        return {
          stale: true,
          reason: `The pending approval details became invalid or unavailable while this dialog was open: ${currentReadiness.reason}`,
        };
      case 'NONE':
        return {
          stale: true,
          reason: `Task ${captured.taskId} no longer has a pending approval.`,
        };
    }
  }

  const live = currentReadiness.target;
  if (live.taskId !== captured.taskId) {
    return {
      stale: true,
      reason: `The active task changed from ${captured.taskId} to ${live.taskId} while this dialog was open. Close this dialog and review the current task before deciding.`,
    };
  }

  if (live.kind !== captured.kind || live.version !== captured.version) {
    const nextLabel =
      live.kind === 'OPERATION' ? `Operation #${live.version}` : `Plan v${live.version}`;
    const prevLabel =
      captured.kind === 'OPERATION'
        ? `Operation #${captured.version}`
        : `Plan v${captured.version}`;
    return {
      stale: true,
      reason: `The pending approval changed from ${prevLabel} to ${nextLabel} while this dialog was open. Close this dialog and review the new item before deciding.`,
    };
  }

  if (captured.kind === 'PLAN' && live.kind === 'PLAN') {
    if (live.planSummary !== captured.planSummary || live.stepCount !== captured.stepCount) {
      return {
        stale: true,
        reason: `Plan v${captured.version} content changed while this dialog was open. Close this dialog and review the updated plan before deciding.`,
      };
    }
    return { stale: false };
  }

  if (captured.kind === 'OPERATION' && live.kind === 'OPERATION') {
    if (live.operationId !== captured.operationId) {
      return {
        stale: true,
        reason: `Operation #${captured.version} was replaced by a different operation record while this dialog was open. Close this dialog and review the new operation before deciding.`,
      };
    }
    if (live.executionId !== captured.executionId) {
      return {
        stale: true,
        reason: `Operation #${captured.version} now belongs to a different execution (${live.executionId}) than the one you reviewed (${captured.executionId}). Close this dialog and review the current execution before deciding.`,
      };
    }
    if (live.operationKind !== captured.operationKind) {
      return {
        stale: true,
        reason: `Operation #${captured.version} changed kind from ${captured.operationKind} to ${live.operationKind} while this dialog was open. Close this dialog and review the updated operation.`,
      };
    }
    if (live.contentFingerprint !== captured.contentFingerprint) {
      return {
        stale: true,
        reason: `The authorized details of Operation #${captured.version} changed while this dialog was open. Close this dialog and review the updated operation before deciding.`,
      };
    }
  }

  return { stale: false };
}

/**
 * Produces contextual, unambiguous button labels and confirmation dialog copy
 * tailored to PLAN vs each supported OPERATION subtype (CHANGE_SET, DELETION,
 * COMMAND, CORRECTION with VERIFICATION vs REVIEW origin).
 */
export function getApprovalCopy(target: ApprovalTarget): ApprovalActionCopy {
  if (target.kind === 'PLAN') {
    return {
      approveButtonLabel: 'Approve Plan',
      rejectButtonLabel: 'Reject Plan',
      approveDialogTitle: 'Approve task plan?',
      approveDialogDescription: `Approving Plan v${target.version} (${target.stepCount} step(s)) authorizes the planned workflow and moves the task to APPROVED. File changes and deletions still require individual approval. Declared commands follow your configured authorization policy, including any commands you have already pre-approved.`,
      approveConfirmLabel: 'Approve Plan',
      approveDestructive: false,
      rejectDialogTitle: 'Reject task plan?',
      rejectDialogDescription: `Rejecting Plan v${target.version} sends the task back to PLANNING with your comment so the Planner can propose a revised plan version.`,
      rejectConfirmLabel: 'Reject Plan',
      rejectPlaceholder: 'Describe what the Planner should adjust in the next plan version…',
      rejectCommentRequiredError:
        'A comment explaining what should change is required to reject a plan.',
      targetBadgeLabel: `PLAN · v${target.version}`,
    };
  }

  const op = target.operation;
  switch (target.operationKind) {
    case 'CHANGE_SET': {
      const fileCount = op.files.length;
      return {
        approveButtonLabel: 'Approve File Changes',
        rejectButtonLabel: 'Reject File Changes',
        approveDialogTitle: `Approve file changes (Operation #${op.number})?`,
        approveDialogDescription: `Confirming authorizes the Backend Executor to apply Operation #${op.number} across ${fileCount} file(s) in the local repository exactly as shown in the unified diffs.`,
        approveConfirmLabel: 'Approve File Changes',
        approveDestructive: false,
        rejectDialogTitle: `Reject file changes (Operation #${op.number})?`,
        rejectDialogDescription: `Rejecting Operation #${op.number} declines these file changes and sends your comment to the Executor so it can propose a new change set with a new operation number.`,
        rejectConfirmLabel: 'Reject File Changes',
        rejectPlaceholder: 'Explain what the Executor should adjust in the revised change set…',
        rejectCommentRequiredError:
          'A comment explaining what should change is required to reject these file changes.',
        targetBadgeLabel: `OPERATION #${op.number} · CHANGE_SET`,
      };
    }

    case 'DELETION': {
      const fileCount = op.files.length;
      return {
        approveButtonLabel: 'Approve File Deletion',
        rejectButtonLabel: 'Reject File Deletion',
        approveDialogTitle: `Approve file deletion (Operation #${op.number})?`,
        approveDialogDescription: `Confirming permanently deletes ${fileCount} file(s) from the local repository as part of Operation #${op.number}. Review every listed path and diff carefully before authorizing removal.`,
        approveConfirmLabel: 'Approve File Deletion',
        approveDestructive: true,
        rejectDialogTitle: `Reject file deletion (Operation #${op.number})?`,
        rejectDialogDescription: `Rejecting Operation #${op.number} skips deleting these ${fileCount} file(s) and allows task execution to continue without removing them.`,
        rejectConfirmLabel: 'Reject File Deletion',
        rejectPlaceholder: 'Explain why these file(s) should not be deleted…',
        rejectCommentRequiredError:
          'A comment is required to record why this file deletion is being rejected.',
        targetBadgeLabel: `OPERATION #${op.number} · DELETION`,
      };
    }

    case 'COMMAND': {
      const cmd = op.command!;
      return {
        approveButtonLabel: 'Approve Command',
        rejectButtonLabel: 'Reject Command',
        approveDialogTitle: `Approve command execution (Operation #${op.number})?`,
        approveDialogDescription: `Confirming authorizes running the user-declared command "${cmd.name}" (Operation #${op.number}) with a ${cmd.timeoutSeconds}s timeout. The command line is read-only and executed directly without a shell.`,
        approveConfirmLabel: 'Approve Command',
        approveDestructive: false,
        rejectDialogTitle: `Reject command execution (Operation #${op.number})?`,
        rejectDialogDescription: `Rejecting Operation #${op.number} skips running "${cmd.name}" and allows the task to continue without executing this command.`,
        rejectConfirmLabel: 'Reject Command',
        rejectPlaceholder: 'Explain why this command should not run now…',
        rejectCommentRequiredError:
          'A comment is required to record why this command execution is being rejected.',
        targetBadgeLabel: `OPERATION #${op.number} · COMMAND`,
      };
    }

    case 'CORRECTION': {
      const correction = op.correction!;
      const isVerification = correction.source === 'VERIFICATION';
      return {
        approveButtonLabel: 'Approve Correction',
        rejectButtonLabel: 'Reject Correction',
        approveDialogTitle: `Approve correction step (Operation #${op.number})?`,
        approveDialogDescription: `Approving Operation #${op.number} adds a new CORRECTION step ("${correction.title}") to the execution. No repository files are modified by this decision. Subsequent file changes and deletions require separate approval, while declared commands follow your configured authorization policy, including any existing pre-approvals.`,
        approveConfirmLabel: 'Approve Correction',
        approveDestructive: false,
        rejectDialogTitle: `Reject correction step (Operation #${op.number})?`,
        rejectDialogDescription: isVerification
          ? `Rejecting this verification-triggered correction ends the task in FAILED (VALIDATION_FAILED) without applying any additional changes. You can fix the files manually and resume or debug later.`
          : `Rejecting this review-triggered correction ends the task in COMPLETED without adding the correction step, leaving the reported review findings open.`,
        rejectConfirmLabel: 'Reject Correction',
        rejectPlaceholder: isVerification
          ? 'Explain why you are declining this verification correction…'
          : 'Explain why you are declining this review correction…',
        rejectCommentRequiredError:
          'A comment is required to record why this correction step is being rejected.',
        targetBadgeLabel: `OPERATION #${op.number} · CORRECTION (${correction.source})`,
      };
    }
  }
}
