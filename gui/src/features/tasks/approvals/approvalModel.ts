import {
  isSupportedOperationKind,
  type SupportedOperationKind,
  type TaskDetail,
  type TaskOperationDetail,
} from '@/types/domain';

/**
 * Immutable snapshot of the exact item the user reviewed and is deciding on.
 * Capturing this when the confirmation dialog opens prevents SSE updates or background
 * refetches from silently substituting another version or operation before submit.
 */
export type ApprovalTarget =
  | {
      kind: 'PLAN';
      version: number;
      planSummary: string;
      stepCount: number;
    }
  | {
      kind: 'OPERATION';
      version: number;
      operationKind: SupportedOperationKind;
      operation: TaskOperationDetail;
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

/**
 * Evaluates whether the current task has complete, verified, and visually supported
 * approval context. Fails closed whenever metadata is absent, operation details fail
 * to load, versions diverge, or the operation kind lacks dedicated UI support.
 */
export function evaluateApprovalReadiness(
  task: TaskDetail,
  operationState: OperationQuerySnapshot,
): ApprovalReadiness {
  if (task.status !== 'WAITING_APPROVAL') {
    return { status: 'NONE' };
  }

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
        version: task.plan.version,
        planSummary: task.plan.summary,
        stepCount: task.steps.length,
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

  // Validate required subtype payload before allowing any decision
  if (op.kind === 'CHANGE_SET' && op.files.length === 0) {
    return {
      status: 'MISSING_METADATA',
      reason: `File change Operation #${op.number} did not include any affected files to inspect. Decisions are blocked until complete details are available.`,
    };
  }

  if (op.kind === 'DELETION' && op.files.length === 0) {
    return {
      status: 'MISSING_METADATA',
      reason: `File deletion Operation #${op.number} did not list any target files to delete. Decisions are blocked until complete details are available.`,
    };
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
      !op.correction.title.trim() ||
      !op.correction.cause.trim() ||
      !op.correction.description.trim())
  ) {
    return {
      status: 'MISSING_METADATA',
      reason: `Correction Operation #${op.number} is missing required cause, title, or description fields from the Backend. Decisions are blocked until complete details are available.`,
    };
  }

  return {
    status: 'READY',
    target: {
      kind: 'OPERATION',
      version: op.number,
      operationKind: op.kind,
      operation: op,
    },
  };
}

/**
 * Checks whether a captured dialog target still matches the live task and operation state.
 * Protects against SSE events or background refetches mutating the pending approval while
 * the confirmation modal is open.
 */
export function isApprovalTargetStale(
  captured: ApprovalTarget,
  currentTask: TaskDetail,
  currentOperation: TaskOperationDetail | null,
): { stale: false } | { stale: true; reason: string } {
  if (currentTask.status !== 'WAITING_APPROVAL') {
    return {
      stale: true,
      reason: `This task is no longer waiting for approval (current state: ${currentTask.status}). Close this dialog to view the latest state.`,
    };
  }

  const pending = currentTask.pendingApproval;
  if (!pending) {
    return {
      stale: true,
      reason:
        'Pending approval metadata is no longer present on this task. Close this dialog and reload.',
    };
  }

  if (pending.kind !== captured.kind || pending.version !== captured.version) {
    const nextLabel =
      pending.kind === 'OPERATION' ? `Operation #${pending.version}` : `Plan v${pending.version}`;
    const prevLabel =
      captured.kind === 'OPERATION'
        ? `Operation #${captured.version}`
        : `Plan v${captured.version}`;
    return {
      stale: true,
      reason: `The pending approval changed from ${prevLabel} to ${nextLabel} while this dialog was open. Close this dialog and review the new item before deciding.`,
    };
  }

  if (captured.kind === 'PLAN' && currentTask.plan?.version !== captured.version) {
    return {
      stale: true,
      reason: `The loaded plan version changed while this dialog was open. Close this dialog and review Plan v${currentTask.plan?.version ?? '?'} before deciding.`,
    };
  }

  if (
    captured.kind === 'OPERATION' &&
    currentOperation &&
    (currentOperation.number !== captured.version ||
      currentOperation.kind !== captured.operationKind ||
      currentOperation.status !== 'WAITING_APPROVAL')
  ) {
    return {
      stale: true,
      reason: `Operation #${captured.version} changed (now #${currentOperation.number}, kind ${currentOperation.kind}, state ${currentOperation.status}). Close this dialog and review the updated details.`,
    };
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
      approveDialogDescription: `Confirming approves Plan v${target.version} (${target.stepCount} step(s)) and moves the task to APPROVED. Individual file changes, deletions, commands, and corrections during execution will still require separate approval.`,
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
      const hasDeletes = op.files.some((f) => f.action === 'DELETE');
      return {
        approveButtonLabel: 'Approve File Changes',
        rejectButtonLabel: 'Reject File Changes',
        approveDialogTitle: `Approve file changes (Operation #${op.number})?`,
        approveDialogDescription: `Confirming authorizes the Backend Executor to apply Operation #${op.number} across ${fileCount} file(s) in the local repository exactly as shown in the unified diff.${hasDeletes ? ' This change set includes file deletion(s).' : ''}`,
        approveConfirmLabel: 'Approve File Changes',
        approveDestructive: hasDeletes,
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
        approveDialogDescription: `Confirming permanently deletes ${fileCount} file(s) from the local repository as part of Operation #${op.number}. Review every listed path carefully before authorizing removal.`,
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
        approveDialogDescription: `Confirming authorizes running the Backend-declared command "${cmd.name}" (Operation #${op.number}) with a ${cmd.timeoutSeconds}s timeout. The command line is read-only and executed directly without a shell.`,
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
        approveDialogDescription: `Confirming adds a new CORRECTION step ("${correction.title}") to the execution. No repository files are modified by accepting this step — every subsequent file change or command will still require separate approval.`,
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
