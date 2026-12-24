import {
  Activity,
  AlertCircle,
  AlertTriangle,
  ArrowLeft,
  Ban,
  Bot,
  CheckCircle2,
  Circle,
  FileCode2,
  History,
  Info,
  ListChecks,
  Play,
  ShieldCheck,
  Terminal,
} from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  BackendUnavailableState,
  EmptyState,
  ErrorState,
  LoadingState,
} from '@/components/feedback/StateViews';
import { PageHeader } from '@/components/shared/PageHeader';
import { TaskStateBadge } from '@/components/shared/TaskStateBadge';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { ConfirmDialog } from '@/components/ui/ConfirmDialog';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import {
  useTaskAction,
  useTaskActivity,
  useTaskDetail,
  useTaskOperationDetail,
} from '@/hooks/useTasks';
import { formatDurationMs, formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import {
  hasDisallowedCommentCharacters,
  type AffectedFile,
  type ExecutionStepOrigin,
  type TaskAgentActivity,
  type TaskIssueSeverity,
  type TaskStepStatus,
} from '@/types/domain';
import { TaskReviewsSection } from '@/features/reviews/TaskReviewsSection';
import {
  evaluateApprovalReadiness,
  getApprovalCopy,
  isApprovalTargetStale,
  type ApprovalTarget,
} from './approvals/approvalModel';
import {
  ApprovalDialogSummary,
  PendingApprovalPanel,
} from './approvals/PendingApprovalPanel';

function activityOutcomeTone(
  outcome: TaskAgentActivity['outcome'],
): NonNullable<BadgeProps['tone']> {
  switch (outcome) {
    case 'SUCCEEDED':
      return 'success';
    case 'REFUSED':
      return 'warning';
    case 'FAILED':
      return 'danger';
    default:
      return 'neutral';
  }
}

function stepTone(status: TaskStepStatus): NonNullable<BadgeProps['tone']> {
  switch (status) {
    case 'COMPLETED':
      return 'success';
    case 'RUNNING':
      return 'info';
    case 'FAILED':
      return 'danger';
    default:
      return 'neutral';
  }
}

function stepOriginTone(origin: ExecutionStepOrigin): NonNullable<BadgeProps['tone']> {
  switch (origin) {
    case 'CORRECTION':
      return 'warning';
    case 'DOCUMENTATION':
      return 'info';
    case 'PLAN':
      return 'neutral';
  }
}

function fileOpTone(operation: AffectedFile['operation']): NonNullable<BadgeProps['tone']> {
  switch (operation) {
    case 'CREATE':
      return 'success';
    case 'MODIFY':
      return 'warning';
    case 'DELETE':
      return 'danger';
    case 'READ':
      return 'neutral';
  }
}

function issueStyle(severity: TaskIssueSeverity): {
  tone: NonNullable<BadgeProps['tone']>;
  borderClass: string;
} {
  switch (severity) {
    case 'CRITICAL':
      return { tone: 'danger', borderClass: 'border-l-2 border-l-[var(--dg-danger)]' };
    case 'WARNING':
      return { tone: 'warning', borderClass: 'border-l-2 border-l-[var(--dg-warning)]' };
    case 'OBSERVATION':
      return { tone: 'info', borderClass: 'border-l-2 border-l-[var(--dg-border-strong)]' };
  }
}

const LIFECYCLE_DIALOG_COPY: Record<
  'cancel' | 'resume',
  { title: string; description: string; confirmLabel: string; destructive: boolean }
> = {
  cancel: {
    title: 'Cancel task?',
    description:
      'Cancelling stops pending work for this task and records the cancellation in the Backend audit history.',
    confirmLabel: 'Cancel Task',
    destructive: true,
  },
  resume: {
    title: 'Resume task?',
    description:
      'Resuming asks the Backend orchestrator to continue this task from its last safe checkpoint.',
    confirmLabel: 'Resume Task',
    destructive: false,
  },
};

type TaskDialogState =
  | { action: 'approve'; target: ApprovalTarget }
  | { action: 'reject'; target: ApprovalTarget }
  | { action: 'cancel' }
  | { action: 'resume' }
  | null;

/**
 * Full operational detail page for a single task (/tasks/:taskId).
 * Lifecycle action buttons (approve, reject, cancel, resume) are gated strictly by the
 * Backend-advertised allowedActions flags and verified approval readiness (PLAN vs OPERATION).
 */
export function TaskDetailPage() {
  const { taskId } = useParams<{ taskId: string }>();
  const { baseUrl, dataMode } = useWorkspace();
  const taskQuery = useTaskDetail(taskId);
  const taskActivityQuery = useTaskActivity(taskId);
  const taskActionMutation = useTaskAction(taskId ?? '');

  const loadedTask = taskQuery.data?.data ?? null;
  const pendingOperationNumber =
    loadedTask?.id === taskId &&
    loadedTask?.status === 'WAITING_APPROVAL' &&
    loadedTask.pendingApproval?.kind === 'OPERATION'
      ? loadedTask.pendingApproval.version
      : null;

  const operationQuery = useTaskOperationDetail(taskId, pendingOperationNumber);

  const [dialogState, setDialogState] = useState<TaskDialogState>(null);
  const [actionNote, setActionNote] = useState('');
  const [noteValidationError, setNoteValidationError] = useState<string | null>(null);
  // Synchronous re-entry lock to prevent duplicate submissions on rapid double-clicks
  // before React re-renders with `taskActionMutation.isPending === true`.
  const submissionLockRef = useRef(false);

  // Immediately close any open confirmation dialog if the route task or workspace connection
  // changes so an open confirmation from one task can never be reused for another.
  useEffect(() => {
    setDialogState(null);
    setActionNote('');
    setNoteValidationError(null);
    submissionLockRef.current = false;
  }, [taskId, baseUrl, dataMode]);

  if (taskQuery.isPending) {
    return (
      <div>
        <PageHeader title="Task Details" description="Loading task context and execution plan…" />
        <LoadingState label="Loading task details…" />
      </div>
    );
  }

  if (taskQuery.isError) {
    return (
      <div className="space-y-4">
        <Link
          to="/tasks"
          className="inline-flex items-center gap-1.5 text-[12px] text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)]"
        >
          <ArrowLeft aria-hidden="true" className="h-3.5 w-3.5" />
          Back to Tasks
        </Link>
        {isApiError(taskQuery.error) && taskQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={taskQuery.error.message}
            onRetry={() => void taskQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load task details"
            error={taskQuery.error}
            onRetry={() => void taskQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const task = taskQuery.data.data;
  const workspaceContext = { routeTaskId: taskId, baseUrl, dataMode };
  const operationSnapshot = {
    isPending: operationQuery.isPending,
    isError: operationQuery.isError,
    error: operationQuery.error,
    operation: operationQuery.data?.data ?? null,
  };
  const approvalReadiness = evaluateApprovalReadiness(task, operationSnapshot, workspaceContext);

  const staleCheck =
    dialogState && (dialogState.action === 'approve' || dialogState.action === 'reject')
      ? isApprovalTargetStale(dialogState.target, task, operationSnapshot, workspaceContext)
      : { stale: false as const };

  function openApprovalDialog(action: 'approve' | 'reject', target: ApprovalTarget) {
    // Re-check readiness before opening the dialog so stale or invalid targets never open.
    const freshness = isApprovalTargetStale(target, task, operationSnapshot, workspaceContext);
    if (freshness.stale) {
      return;
    }
    taskActionMutation.reset();
    setNoteValidationError(null);
    setActionNote('');
    setDialogState({ action, target });
  }

  async function handleConfirmAction() {
    if (!dialogState || submissionLockRef.current || taskActionMutation.isPending) {
      return;
    }

    const trimmedNote = actionNote.trim();

    if (dialogState.action === 'approve' || dialogState.action === 'reject') {
      // Re-verify full task/operation/diff/workspace freshness synchronously before sending.
      const freshness = isApprovalTargetStale(
        dialogState.target,
        task,
        operationSnapshot,
        workspaceContext,
      );
      if (freshness.stale) {
        return;
      }

      if (dialogState.action === 'reject') {
        const copy = getApprovalCopy(dialogState.target);
        if (!trimmedNote) {
          setNoteValidationError(copy.rejectCommentRequiredError);
          return;
        }
        if (hasDisallowedCommentCharacters(trimmedNote)) {
          setNoteValidationError(
            'Rejection comments cannot contain control characters or invisible formatting characters.',
          );
          return;
        }
      }

      setNoteValidationError(null);
      submissionLockRef.current = true;
      try {
        if (dialogState.action === 'reject') {
          await taskActionMutation.mutateAsync({
            action: 'reject',
            taskId: dialogState.target.taskId,
            input: {
              kind: dialogState.target.kind,
              version: dialogState.target.version,
              comment: trimmedNote,
            },
          });
        } else {
          await taskActionMutation.mutateAsync({
            action: 'approve',
            taskId: dialogState.target.taskId,
            input: {
              kind: dialogState.target.kind,
              version: dialogState.target.version,
              ...(trimmedNote ? { note: trimmedNote } : {}),
            },
          });
        }
        setDialogState(null);
        setActionNote('');
      } catch {
        // Close dialog so inline error/conflict alert and refreshed task state are immediately visible.
        setDialogState(null);
      } finally {
        submissionLockRef.current = false;
      }
      return;
    }

    setNoteValidationError(null);
    submissionLockRef.current = true;
    try {
      await taskActionMutation.mutateAsync({
        action: dialogState.action,
        input: trimmedNote ? { note: trimmedNote } : undefined,
      });
      setDialogState(null);
      setActionNote('');
    } catch {
      setDialogState(null);
    } finally {
      submissionLockRef.current = false;
    }
  }

  const activeDialogCopy = (() => {
    const currentDialog = dialogState;
    if (!currentDialog) return null;
    if (currentDialog.action === 'cancel' || currentDialog.action === 'resume') {
      return {
        ...LIFECYCLE_DIALOG_COPY[currentDialog.action],
        placeholder: 'Document the reason for this decision…',
        isReject: false,
        target: null as ApprovalTarget | null,
      };
    }
    const copy = getApprovalCopy(currentDialog.target);
    if (currentDialog.action === 'reject') {
      return {
        title: copy.rejectDialogTitle,
        description: copy.rejectDialogDescription,
        confirmLabel: copy.rejectConfirmLabel,
        destructive: true,
        placeholder: copy.rejectPlaceholder,
        isReject: true,
        target: currentDialog.target,
      };
    }
    return {
      title: copy.approveDialogTitle,
      description: copy.approveDialogDescription,
      confirmLabel: copy.approveConfirmLabel,
      destructive: copy.approveDestructive,
      placeholder: 'Document the reason for this decision…',
      isReject: false,
      target: currentDialog.target,
    };
  })();

  const isConflictError =
    taskActionMutation.isError &&
    isApiError(taskActionMutation.error) &&
    taskActionMutation.error.kind === 'CONFLICT' &&
    (taskActionMutation.error.code === 'APPROVAL_OUTDATED' ||
      taskActionMutation.error.code === 'INVALID_STATE');

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Link
          to="/tasks"
          className="inline-flex items-center gap-1.5 text-[12px] text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)]"
        >
          <ArrowLeft aria-hidden="true" className="h-3.5 w-3.5" />
          Back to Tasks
        </Link>
        <div className="flex items-center gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
          <span>{task.id}</span>
          <span>·</span>
          <Link
            to={`/projects/${task.projectId}`}
            className="text-[var(--dg-text-secondary)] hover:text-[var(--dg-accent)] hover:underline"
          >
            {task.projectName}
          </Link>
          <span>·</span>
          <span className="tabular-nums">updated {formatShortTimestamp(task.updatedAt)}</span>
        </div>
      </div>

      <PageHeader
        title={task.title}
        description={`Task ${task.id} in ${task.projectName}`}
        actions={
          <>
            {task.model && (
              <Badge tone="neutral" mono>
                model: {task.model}
              </Badge>
            )}
            <TaskStateBadge status={task.status} />
            {task.allowedActions.canResume && (
              <Button
                size="sm"
                variant="primary"
                onClick={() => {
                  taskActionMutation.reset();
                  setNoteValidationError(null);
                  setActionNote('');
                  setDialogState({ action: 'resume' });
                }}
              >
                <Play aria-hidden="true" className="h-3.5 w-3.5" />
                Resume Task
              </Button>
            )}
            {task.allowedActions.canCancel && (
              <Button
                size="sm"
                variant="danger"
                onClick={() => {
                  taskActionMutation.reset();
                  setNoteValidationError(null);
                  setActionNote('');
                  setDialogState({ action: 'cancel' });
                }}
              >
                <Ban aria-hidden="true" className="h-3.5 w-3.5" />
                Cancel Task
              </Button>
            )}
          </>
        }
      />

      {taskActionMutation.isError && (
        <ErrorState
          title={
            isConflictError
              ? 'Approval conflict — latest task state reloaded'
              : 'Task action rejected by Backend'
          }
          error={taskActionMutation.error}
          onRetry={() => {
            void taskQuery.refetch();
            if (pendingOperationNumber !== null) {
              void operationQuery.refetch();
            }
          }}
        />
      )}

      {/* Kind-aware Pending Approval review surface (PLAN vs CHANGE_SET / DELETION / COMMAND / CORRECTION) */}
      {task.status === 'WAITING_APPROVAL' && (
        <PendingApprovalPanel
          task={task}
          readiness={approvalReadiness}
          disabled={taskActionMutation.isPending}
          onApproveClick={(target) => openApprovalDialog('approve', target)}
          onRejectClick={(target) => openApprovalDialog('reject', target)}
          onRetryOperation={() => void operationQuery.refetch()}
          onReloadTask={() => {
            void taskQuery.refetch();
            if (pendingOperationNumber !== null) {
              void operationQuery.refetch();
            }
          }}
        />
      )}

      {/* Objective, Context & Involved Agents */}
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-3">
        <Panel className="xl:col-span-2" title="Objective &amp; Context">
          <div className="space-y-3 text-[13px]">
            <div>
              <h3 className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                Objective
              </h3>
              <p className="mt-1 text-[var(--dg-text-primary)]">{task.objective}</p>
            </div>
            <div className="border-t border-[var(--dg-border-subtle)] pt-3">
              <h3 className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                Context
              </h3>
              <p className="mt-1 text-[var(--dg-text-secondary)]">{task.context}</p>
            </div>
          </div>
        </Panel>

        <Panel
          title="Agents Involved"
          subtitle={task.activeAgent ? `Active: ${task.activeAgent}` : 'No agent currently active'}
          action={<Bot aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          <div className="space-y-3">
            <div className="flex flex-wrap gap-1.5">
              {task.involvedAgents.map((agent) => (
                <Badge
                  key={agent}
                  tone={agent === task.activeAgent ? 'info' : 'neutral'}
                  mono
                >
                  {agent}
                </Badge>
              ))}
            </div>
            <dl className="space-y-1.5 border-t border-[var(--dg-border-subtle)] pt-3 text-[12px]">
              <div className="flex items-center justify-between gap-2">
                <dt className="text-[var(--dg-text-muted)]">Created</dt>
                <dd className="font-mono tabular-nums text-[var(--dg-text-secondary)]">
                  {formatShortTimestamp(task.createdAt)}
                </dd>
              </div>
              <div className="flex items-center justify-between gap-2">
                <dt className="text-[var(--dg-text-muted)]">Last updated</dt>
                <dd className="font-mono tabular-nums text-[var(--dg-text-secondary)]">
                  {formatShortTimestamp(task.updatedAt)}
                </dd>
              </div>
            </dl>
          </div>
        </Panel>
      </div>

      {/* Plan & Acceptance Criteria */}
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-3">
        <Panel
          className="xl:col-span-2"
          title="Execution Plan"
          subtitle={
            task.plan
              ? `Generated by ${task.plan.generatedBy} at ${formatShortTimestamp(task.plan.generatedAt)}`
              : 'No execution plan generated yet'
          }
          action={<ListChecks aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          {!task.plan ? (
            <EmptyState
              title="Plan not generated yet"
              description="The Planner agent populates the implementation plan and steps once task analysis finishes."
            />
          ) : (
            <div className="space-y-3 text-[13px]">
              <div>
                <h3 className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                  Summary
                </h3>
                <p className="mt-1 text-[var(--dg-text-primary)]">{task.plan.summary}</p>
              </div>
              <div className="border-t border-[var(--dg-border-subtle)] pt-3">
                <h3 className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                  Approach
                </h3>
                <p className="mt-1 text-[var(--dg-text-secondary)]">{task.plan.approach}</p>
              </div>
            </div>
          )}
        </Panel>

        <Panel
          title="Acceptance Criteria"
          subtitle={`${task.acceptanceCriteria.filter((c) => c.satisfied).length} of ${task.acceptanceCriteria.length} satisfied`}
        >
          {task.acceptanceCriteria.length === 0 ? (
            <EmptyState
              title="No criteria defined"
              description="Acceptance criteria appear alongside the task plan."
            />
          ) : (
            <ul className="space-y-2 text-[12px]">
              {task.acceptanceCriteria.map((criterion) => (
                <li key={criterion.id} className="flex items-start gap-2">
                  {criterion.satisfied ? (
                    <CheckCircle2
                      aria-hidden="true"
                      className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-success)]"
                    />
                  ) : (
                    <Circle
                      aria-hidden="true"
                      className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-text-muted)]"
                    />
                  )}
                  <span
                    className={
                      criterion.satisfied
                        ? 'text-[var(--dg-text-primary)]'
                        : 'text-[var(--dg-text-secondary)]'
                    }
                  >
                    {criterion.description}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </Panel>
      </div>

      {/* Planned & Executed Steps (supports dynamic DOCUMENTATION / CORRECTION steps in B7.3) */}
      <Panel
        title="Steps"
        subtitle={
          task.progress && task.progress.totalSteps !== null
            ? `${task.progress.completedSteps} of ${task.progress.totalSteps} step(s) completed${task.steps.length > 0 ? ` · ${task.steps.length} listed` : ''}`
            : `${task.steps.length} step(s)`
        }
        action={
          task.progress &&
          task.progress.totalSteps !== null &&
          task.progress.totalSteps > 0 ? (
            <div className="flex items-center gap-2 font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
              <span>
                {Math.min(
                  100,
                  Math.round(
                    (task.progress.completedSteps / Math.max(1, task.progress.totalSteps)) * 100,
                  ),
                )}
                %
              </span>
              <div
                role="progressbar"
                aria-label="Task step progress"
                aria-valuenow={task.progress.completedSteps}
                aria-valuemin={0}
                aria-valuemax={task.progress.totalSteps}
                className="h-1.5 w-24 overflow-hidden rounded-full bg-[var(--dg-bg-subtle)]"
              >
                <div
                  className="h-full bg-[var(--dg-accent)] transition-all"
                  style={{
                    width: `${Math.min(100, (task.progress.completedSteps / Math.max(1, task.progress.totalSteps)) * 100)}%`,
                  }}
                />
              </div>
            </div>
          ) : undefined
        }
      >
        {task.steps.length === 0 ? (
          <EmptyState
            title="No steps scheduled"
            description="Steps will be listed once the Planner breaks down this task."
          />
        ) : (
          <ol className="divide-y divide-[var(--dg-border-subtle)]">
            {task.steps.map((step) => (
              <li
                key={step.id}
                className="flex flex-wrap items-start justify-between gap-3 py-3 first:pt-0 last:pb-0"
              >
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">
                      #{step.order}
                    </span>
                    <span className="text-[13px] font-medium text-[var(--dg-text-primary)]">
                      {step.title}
                    </span>
                    {step.origin && step.origin !== 'PLAN' && (
                      <Badge tone={stepOriginTone(step.origin)} mono>
                        {step.origin}
                      </Badge>
                    )}
                  </div>
                  <p className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
                    {step.description}
                  </p>
                </div>
                <div className="flex shrink-0 items-center gap-2">
                  <Badge tone="neutral" mono>
                    {step.agent}
                  </Badge>
                  <Badge tone={stepTone(step.status)} mono>
                    {step.status}
                  </Badge>
                  <span className="font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
                    {formatDurationMs(step.durationMs)}
                  </span>
                </div>
              </li>
            ))}
          </ol>
        )}
      </Panel>

      {/* Affected Files & Results / Issues */}
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
        <Panel
          title="Affected Files"
          subtitle="Files inspected or modified under Backend file policy"
          action={<FileCode2 aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          {task.affectedFiles.length === 0 ? (
            <EmptyState
              title="No affected files recorded"
              description="Files read or changed during planning and execution will appear here."
            />
          ) : (
            <ul className="divide-y divide-[var(--dg-border-subtle)] text-[12px]">
              {task.affectedFiles.map((file) => (
                <li key={`${file.operation}-${file.path}`} className="py-2 first:pt-0 last:pb-0">
                  <div className="flex items-center gap-2">
                    <Badge tone={fileOpTone(file.operation)} mono>
                      {file.operation}
                    </Badge>
                    <span className="truncate font-mono text-[var(--dg-text-primary)]">
                      {file.path}
                    </span>
                  </div>
                  {file.summary && (
                    <p className="mt-1 text-[11px] text-[var(--dg-text-muted)]">{file.summary}</p>
                  )}
                </li>
              ))}
            </ul>
          )}
        </Panel>

        <Panel title="Results &amp; Issues" subtitle="Observed outcomes and reported findings">
          <div className="space-y-4">
            <div>
              <h3 className="mb-2 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                Results
              </h3>
              {task.results.length === 0 ? (
                <p className="text-[12px] text-[var(--dg-text-muted)]">
                  No execution results recorded yet.
                </p>
              ) : (
                <ul className="space-y-1.5 text-[12px] text-[var(--dg-text-primary)]">
                  {task.results.map((result, idx) => (
                    <li key={idx} className="flex items-start gap-2">
                      <CheckCircle2
                        aria-hidden="true"
                        className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--dg-success)]"
                      />
                      <span>{result}</span>
                    </li>
                  ))}
                </ul>
              )}
            </div>

            <div className="border-t border-[var(--dg-border-subtle)] pt-3">
              <h3 className="mb-2 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                Issues ({task.issues.length})
              </h3>
              {task.issues.length === 0 ? (
                <p className="text-[12px] text-[var(--dg-text-muted)]">
                  No issues reported for this task.
                </p>
              ) : (
                <ul className="space-y-2">
                  {task.issues.map((issue) => {
                    const style = issueStyle(issue.severity);
                    return (
                      <li
                        key={issue.id}
                        className={`rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px] ${style.borderClass}`}
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="flex items-center gap-1.5 font-medium text-[var(--dg-text-primary)]">
                            {issue.severity === 'CRITICAL' ? (
                              <AlertCircle aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-danger)]" />
                            ) : issue.severity === 'WARNING' ? (
                              <AlertTriangle aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-warning)]" />
                            ) : (
                              <Info aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-info)]" />
                            )}
                            {issue.title}
                          </span>
                          <Badge tone={style.tone} mono>
                            {issue.severity}
                          </Badge>
                        </div>
                        <p className="mt-1 text-[var(--dg-text-secondary)]">{issue.description}</p>
                        {issue.filePath && (
                          <p className="mt-1 font-mono text-[11px] text-[var(--dg-text-muted)]">
                            {issue.filePath}
                          </p>
                        )}
                      </li>
                    );
                  })}
                </ul>
              )}
            </div>
          </div>
        </Panel>
      </div>

      {/* B7.1 Agent & Tool Activity Log (GET /api/v1/tasks/{taskId}/activity) */}
      <Panel
        title="Agent Activity"
        subtitle="Persisted Orchestrator and Planner events & tool calls (updates live via SSE)"
        action={<Activity aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
      >
        {taskActivityQuery.isPending ? (
          <LoadingState label="Loading agent activity…" />
        ) : taskActivityQuery.isError ? (
          <ErrorState
            title="Could not load task agent activity"
            error={taskActivityQuery.error}
            onRetry={() => void taskActivityQuery.refetch()}
          />
        ) : taskActivityQuery.data.data.length === 0 ? (
          <EmptyState
            title="No agent activity recorded yet"
            description="Orchestrator and Planner steps, tool calls, and outcomes will appear here automatically as agents work on this task."
          />
        ) : (
          <ol className="space-y-2 text-[12px]" aria-label="Task agent activity log">
            {taskActivityQuery.data.data.map((entry) => (
              <li
                key={entry.sequence}
                className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-3 py-2"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <span className="font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
                      #{entry.sequence}
                    </span>
                    <Badge tone="info" mono>
                      {entry.agentId}
                    </Badge>
                    <Badge tone="neutral" mono>
                      {entry.kind}
                    </Badge>
                    {entry.tool && (
                      <Badge tone="neutral" mono>
                        <Terminal aria-hidden="true" className="h-3 w-3" />
                        {entry.tool}
                      </Badge>
                    )}
                    {entry.outcome && (
                      <Badge tone={activityOutcomeTone(entry.outcome)} mono>
                        {entry.outcome}
                      </Badge>
                    )}
                  </div>
                  <span className="font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
                    {formatShortTimestamp(entry.at)}
                  </span>
                </div>
                <p className="mt-1 whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
                  {entry.summary}
                </p>
              </li>
            ))}
          </ol>
        )}
      </Panel>

      {/* B7.3 Task-Scoped Reviews (GET/POST /api/v1/tasks/{taskId}/reviews) */}
      <TaskReviewsSection taskId={task.id} taskStatus={task.status} />

      {/* Approvals & Lifecycle History */}
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
        <Panel
          title="Approvals"
          subtitle="Explicit human decisions recorded by Backend"
          action={<ShieldCheck aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          {task.approvals.length === 0 ? (
            <EmptyState
              title="No approval decisions yet"
              description="Human approvals, cancellations, and resume actions are audited here."
            />
          ) : (
            <ul className="space-y-2.5 text-[12px]">
              {task.approvals.map((record) => (
                <li
                  key={record.id}
                  className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3"
                >
                  <div className="flex items-center justify-between gap-2">
                    <Badge
                      tone={
                        record.decision === 'APPROVED'
                          ? 'success'
                          : record.decision === 'CANCELLED' || record.decision === 'REJECTED'
                            ? 'danger'
                            : 'info'
                      }
                      mono
                    >
                      {record.decision}
                    </Badge>
                    <span className="font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
                      {formatShortTimestamp(record.decidedAt)}
                    </span>
                  </div>
                  <p className="mt-1 font-mono text-[11px] text-[var(--dg-text-secondary)]">
                    By {record.decidedBy}
                  </p>
                  {record.note && (
                    <p className="mt-1 text-[var(--dg-text-primary)]">{record.note}</p>
                  )}
                </li>
              ))}
            </ul>
          )}
        </Panel>

        <Panel
          title="History"
          subtitle="State transitions and operational timeline"
          action={<History aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          {task.history.length === 0 ? (
            <EmptyState
              title="No history entries"
              description="State transitions appear chronologically as the task progresses."
            />
          ) : (
            <ul className="space-y-2.5">
              {task.history.map((entry) => (
                <li
                  key={entry.id}
                  className="border-l-2 border-[var(--dg-border-default)] pl-3 text-[12px]"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
                    <span>{entry.actor}</span>
                    <span className="tabular-nums">{formatShortTimestamp(entry.timestamp)}</span>
                  </div>
                  {(entry.fromStatus || entry.toStatus) && (
                    <div className="mt-1 flex flex-wrap items-center gap-1.5 font-mono text-[11px]">
                      {entry.fromStatus && <TaskStateBadge status={entry.fromStatus} />}
                      {entry.fromStatus && entry.toStatus && (
                        <span className="text-[var(--dg-text-muted)]">→</span>
                      )}
                      {entry.toStatus && <TaskStateBadge status={entry.toStatus} />}
                    </div>
                  )}
                  <p className="mt-1 text-[var(--dg-text-secondary)]">{entry.summary}</p>
                </li>
              ))}
            </ul>
          )}
        </Panel>
      </div>

      {/* Confirmation dialog for human-in-the-loop actions */}
      {activeDialogCopy && (
        <ConfirmDialog
          open={Boolean(dialogState)}
          onOpenChange={(open) => {
            if (!open) {
              setDialogState(null);
              setActionNote('');
              setNoteValidationError(null);
            }
          }}
          title={activeDialogCopy.title}
          description={activeDialogCopy.description}
          confirmLabel={activeDialogCopy.confirmLabel}
          destructive={activeDialogCopy.destructive}
          pending={taskActionMutation.isPending}
          confirmDisabled={staleCheck.stale}
          size={activeDialogCopy.target ? 'lg' : 'md'}
          onConfirm={() => void handleConfirmAction()}
        >
          <div className="space-y-3">
            {staleCheck.stale && (
              <div
                role="alert"
                className="rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]/50 p-3 text-[12px] text-[var(--dg-text-primary)]"
              >
                <p className="font-semibold">Pending approval changed — confirmation blocked</p>
                <p className="mt-1 text-[var(--dg-text-secondary)]">{staleCheck.reason}</p>
              </div>
            )}

            {activeDialogCopy.target && (
              <ApprovalDialogSummary target={activeDialogCopy.target} />
            )}

            <div>
              <label
                htmlFor="task-action-note"
                className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
              >
                {activeDialogCopy.isReject
                  ? 'Rejection comment (required)'
                  : 'Audit note (optional)'}
              </label>
              <Input
                id="task-action-note"
                value={actionNote}
                disabled={staleCheck.stale}
                onChange={(event) => {
                  setActionNote(event.target.value);
                  if (noteValidationError) setNoteValidationError(null);
                }}
                placeholder={activeDialogCopy.placeholder}
                aria-invalid={Boolean(noteValidationError)}
              />
              {noteValidationError && (
                <p role="alert" className="mt-1 text-[11px] text-[var(--dg-danger)]">
                  {noteValidationError}
                </p>
              )}
            </div>
          </div>
        </ConfirmDialog>
      )}
    </div>
  );
}
