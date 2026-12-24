import {
  Activity,
  AlertCircle,
  AlertTriangle,
  ArrowLeft,
  Ban,
  Bot,
  Bug,
  CheckCircle2,
  Circle,
  FileCode2,
  History,
  Info,
  ListChecks,
  Play,
  RefreshCw,
  ShieldCheck,
  Terminal,
} from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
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
import { useUpdateProject } from '@/hooks/useProjects';
import {
  useExecuteTask,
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
import { TaskOperationsHistorySection } from './TaskOperationsHistorySection';
import {
  evaluateApprovalReadiness,
  getApprovalCopy,
  isApprovalTargetStale,
  type ApprovalTarget,
} from './approvals/approvalModel';
import {
  captureLifecycleTarget,
  captureWriteNotAllowedContext,
  validateLifecycleTarget,
  writeContextToLifecycleTarget,
  type TaskLifecycleTarget,
  type WriteNotAllowedContext,
} from './approvals/lifecycleGuard';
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
  'cancel' | 'resume' | 'execute' | 'replan' | 'debug' | 'enableWritesAndExecute',
  {
    title: string;
    description: string;
    confirmLabel: string;
    destructive: boolean;
    showNoteInput: boolean;
  }
> = {
  cancel: {
    title: 'Cancel task?',
    description:
      'Cancelling stops pending work for this task and records the cancellation in the Backend audit history.',
    confirmLabel: 'Cancel Task',
    destructive: true,
    showNoteInput: true,
  },
  resume: {
    title: 'Resume task?',
    description:
      'Resuming asks the Backend orchestrator to continue this task from its last safe checkpoint.',
    confirmLabel: 'Resume Task',
    destructive: false,
    showNoteInput: true,
  },
  execute: {
    title: 'Execute approved plan?',
    description:
      'Starting execution runs the approved plan step by step. File changes and deletions still require individual approval before anything is written. Declared commands follow your configured authorization policy, including any pre-approved commands.',
    confirmLabel: 'Start Execution',
    destructive: false,
    showNoteInput: false,
  },
  replan: {
    title: 'Create a new plan from current disk state?',
    description:
      'Replanning moves this failed task back to PLANNING using what is currently on disk as the new starting point. Earlier written files stay on disk, and the new plan will wait for explicit approval.',
    confirmLabel: 'Replan Task',
    destructive: false,
    showNoteInput: false,
  },
  debug: {
    title: 'Run verification & debugger?',
    description:
      'Debugging re-runs the project verification commands on the current files and restores correction rounds so the Debugger can propose a new CORRECTION step if verification still fails.',
    confirmLabel: 'Start Debug Run',
    destructive: false,
    showNoteInput: false,
  },
  enableWritesAndExecute: {
    title: 'Enable repository writes for this project and start execution?',
    description:
      'Enabling repositoryWriteAllowed changes the project-level write policy (not only this task) and remains enabled after execution finishes or fails. Enabling writes (PATCH project) and starting execution (POST execute) are two independent requests, not atomic. Individual file changes, deletions, and commands continue to follow DocGen approval and command policies.',
    confirmLabel: 'Enable Writes & Execute',
    destructive: false,
    showNoteInput: false,
  },
};

type TaskDialogState =
  | { action: 'approve'; target: ApprovalTarget }
  | { action: 'reject'; target: ApprovalTarget }
  | { action: 'cancel' }
  | { action: 'resume' }
  | { action: 'execute'; target: TaskLifecycleTarget }
  | { action: 'replan'; target: TaskLifecycleTarget }
  | { action: 'debug'; target: TaskLifecycleTarget }
  | { action: 'enableWritesAndExecute'; target: TaskLifecycleTarget }
  | null;

interface PartialWriteOutcome {
  taskId: string;
  projectId: string;
  projectName: string;
  writesAlreadyEnabled: boolean;
  errorCode: string | null;
  errorMessage: string;
}

/**
 * Full operational detail page for a single task (/tasks/:taskId).
 * Lifecycle action buttons (approve, reject, execute, cancel, resume, replan, debug) are gated
 * strictly by Backend-advertised allowedActions flags and verified approval readiness.
 */
export function TaskDetailPage() {
  const { taskId } = useParams<{ taskId: string }>();
  const { apiClient, baseUrl, dataMode } = useWorkspace();
  const queryClient = useQueryClient();
  const taskQuery = useTaskDetail(taskId);
  const taskActivityQuery = useTaskActivity(taskId);
  const taskActionMutation = useTaskAction(taskId ?? '');
  const executeTaskMutation = useExecuteTask(taskId ?? '');
  const updateProjectMutation = useUpdateProject(taskQuery.data?.data.projectId ?? '');

  const loadedTask = taskQuery.data?.data ?? null;
  const loadedProjectId = loadedTask && loadedTask.id === taskId ? loadedTask.projectId : undefined;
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
  const [writeNotAllowedContext, setWriteNotAllowedContext] =
    useState<WriteNotAllowedContext | null>(null);
  const [partialWriteOutcome, setPartialWriteOutcome] = useState<PartialWriteOutcome | null>(null);
  const [staleLifecycleNotice, setStaleLifecycleNotice] = useState<string | null>(null);
  const [revalidatingTarget, setRevalidatingTarget] = useState(false);

  // Synchronous re-entry lock to prevent duplicate submissions on rapid double-clicks
  // before React re-renders with `isPending === true`.
  const submissionLockRef = useRef(false);
  // Monotonic generation counter incremented whenever task, project, or workspace connection
  // changes so in-flight async revalidation/mutation responses from an old context are ignored.
  const contextGenerationRef = useRef(0);
  const prevProjectIdRef = useRef<string | undefined>(undefined);
  const latestWorkspaceRef = useRef({ routeTaskId: taskId, baseUrl, dataMode });
  latestWorkspaceRef.current = { routeTaskId: taskId, baseUrl, dataMode };

  const resetMutationsRef = useRef(() => {
    taskActionMutation.reset();
    executeTaskMutation.reset();
    updateProjectMutation.reset();
  });
  resetMutationsRef.current = () => {
    taskActionMutation.reset();
    executeTaskMutation.reset();
    updateProjectMutation.reset();
  };

  // Immediately close open dialogs, clear stale errors, and reset mutations whenever the
  // route task or workspace connection changes so confirmations/errors never leak across tasks.
  useEffect(() => {
    contextGenerationRef.current += 1;
    prevProjectIdRef.current = undefined;
    setDialogState(null);
    setActionNote('');
    setNoteValidationError(null);
    setWriteNotAllowedContext(null);
    setPartialWriteOutcome(null);
    setStaleLifecycleNotice(null);
    setRevalidatingTarget(false);
    submissionLockRef.current = false;
    resetMutationsRef.current();
  }, [taskId, baseUrl, dataMode]);

  // Also reset write/lifecycle contexts if the loaded task's projectId changes to a different project.
  useEffect(() => {
    if (!loadedProjectId) return;
    if (prevProjectIdRef.current && prevProjectIdRef.current !== loadedProjectId) {
      contextGenerationRef.current += 1;
      setDialogState(null);
      setWriteNotAllowedContext(null);
      setPartialWriteOutcome(null);
      setStaleLifecycleNotice(null);
      setRevalidatingTarget(false);
      submissionLockRef.current = false;
      resetMutationsRef.current();
    }
    prevProjectIdRef.current = loadedProjectId;
  }, [loadedProjectId]);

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

  const staleCheck: { stale: false } | { stale: true; reason: string; heading: string } = (() => {
    if (!dialogState) return { stale: false as const };
    if (dialogState.action === 'approve' || dialogState.action === 'reject') {
      const approvalStale = isApprovalTargetStale(
        dialogState.target,
        task,
        operationSnapshot,
        workspaceContext,
      );
      if (approvalStale.stale) {
        return {
          stale: true as const,
          heading: 'Pending approval changed — confirmation blocked',
          reason: approvalStale.reason,
        };
      }
      return { stale: false as const };
    }
    if (
      dialogState.action === 'execute' ||
      dialogState.action === 'enableWritesAndExecute' ||
      dialogState.action === 'replan' ||
      dialogState.action === 'debug'
    ) {
      const check = validateLifecycleTarget(dialogState.target, task, workspaceContext);
      if (!check.valid) {
        return {
          stale: true as const,
          heading: 'Task context changed — confirmation blocked',
          reason: check.reason,
        };
      }
    }
    return { stale: false as const };
  })();

  const writeNotAllowedValidation = writeNotAllowedContext
    ? validateLifecycleTarget(
        writeContextToLifecycleTarget(writeNotAllowedContext),
        task,
        workspaceContext,
      )
    : null;
  const showWriteNotAllowedBanner = Boolean(
    writeNotAllowedContext && writeNotAllowedValidation?.valid,
  );

  function openApprovalDialog(action: 'approve' | 'reject', target: ApprovalTarget) {
    // Re-check readiness before opening the dialog so stale or invalid targets never open.
    const freshness = isApprovalTargetStale(target, task, operationSnapshot, workspaceContext);
    if (freshness.stale) {
      return;
    }
    taskActionMutation.reset();
    setStaleLifecycleNotice(null);
    setNoteValidationError(null);
    setActionNote('');
    setDialogState({ action, target });
  }

  async function handleConfirmAction() {
    if (
      !dialogState ||
      submissionLockRef.current ||
      taskActionMutation.isPending ||
      executeTaskMutation.isPending ||
      updateProjectMutation.isPending ||
      revalidatingTarget
    ) {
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

    if (
      dialogState.action === 'execute' ||
      dialogState.action === 'enableWritesAndExecute' ||
      dialogState.action === 'replan' ||
      dialogState.action === 'debug'
    ) {
      const target = dialogState.target;
      const syncCheck = validateLifecycleTarget(target, task, latestWorkspaceRef.current);
      if (!syncCheck.valid) {
        setStaleLifecycleNotice(syncCheck.reason);
        setDialogState(null);
        return;
      }

      const generation = contextGenerationRef.current;
      setNoteValidationError(null);
      setStaleLifecycleNotice(null);
      setPartialWriteOutcome(null);
      submissionLockRef.current = true;
      setRevalidatingTarget(true);

      try {
        // Authoritative pre-mutation revalidation directly from Backend so stale cache
        // entries or missed SSE events can never authorize a project write or execution.
        const freshTaskEnvelope = await apiClient.getTask(target.taskId);
        if (generation !== contextGenerationRef.current) {
          return;
        }
        queryClient.setQueryData(
          ['task', target.taskId, apiClient.mode, apiClient.baseUrl],
          freshTaskEnvelope,
        );
        const freshCheck = validateLifecycleTarget(
          target,
          freshTaskEnvelope.data,
          latestWorkspaceRef.current,
        );
        if (!freshCheck.valid) {
          setStaleLifecycleNotice(freshCheck.reason);
          setWriteNotAllowedContext(null);
          setDialogState(null);
          void queryClient.invalidateQueries({ queryKey: ['task', target.taskId] });
          void queryClient.invalidateQueries({ queryKey: ['tasks'] });
          return;
        }

        if (dialogState.action === 'enableWritesAndExecute') {
          let writesAlreadyEnabled = false;
          try {
            const freshProjectEnvelope = await apiClient.getProject(target.projectId);
            if (generation !== contextGenerationRef.current) {
              return;
            }
            queryClient.setQueryData(
              ['project', target.projectId, apiClient.mode, apiClient.baseUrl],
              freshProjectEnvelope,
            );
            writesAlreadyEnabled = freshProjectEnvelope.data.repositoryWriteAllowed === true;
          } catch (projectError) {
            if (generation !== contextGenerationRef.current) {
              return;
            }
            setStaleLifecycleNotice(
              projectError instanceof Error
                ? `Could not verify current project write policy before enabling writes: ${projectError.message}`
                : 'Could not verify current project write policy before enabling writes.',
            );
            setDialogState(null);
            return;
          }

          setRevalidatingTarget(false);

          if (!writesAlreadyEnabled) {
            try {
              await updateProjectMutation.mutateAsync({
                projectId: target.projectId,
                input: { repositoryWriteAllowed: true },
              });
            } catch {
              // PATCH failed — project permission was NOT changed; do not call POST /execute.
              if (generation === contextGenerationRef.current) {
                setDialogState(null);
              }
              return;
            }
          }

          if (generation !== contextGenerationRef.current) {
            // Context changed while PATCH was in flight — never start execution in a new context.
            return;
          }

          executeTaskMutation.reset();
          try {
            await executeTaskMutation.mutateAsync(target.taskId);
            if (generation === contextGenerationRef.current) {
              setWriteNotAllowedContext(null);
              setPartialWriteOutcome(null);
              setDialogState(null);
            }
          } catch (execError) {
            if (generation === contextGenerationRef.current) {
              setWriteNotAllowedContext(null);
              setPartialWriteOutcome({
                taskId: target.taskId,
                projectId: target.projectId,
                projectName: target.projectName,
                writesAlreadyEnabled,
                errorCode: isApiError(execError) ? (execError.code ?? execError.kind) : null,
                errorMessage:
                  execError instanceof Error
                    ? execError.message
                    : 'Execution request failed after project writes were enabled.',
              });
              setDialogState(null);
              void queryClient.invalidateQueries({ queryKey: ['task', target.taskId] });
              void queryClient.invalidateQueries({ queryKey: ['project', target.projectId] });
            }
          }
          return;
        }

        setRevalidatingTarget(false);

        if (dialogState.action === 'execute') {
          try {
            await executeTaskMutation.mutateAsync(target.taskId);
            if (generation === contextGenerationRef.current) {
              setWriteNotAllowedContext(null);
              setDialogState(null);
            }
          } catch (execError) {
            if (generation === contextGenerationRef.current) {
              if (
                isApiError(execError) &&
                execError.kind === 'CONFLICT' &&
                execError.code === 'WRITE_NOT_ALLOWED'
              ) {
                setWriteNotAllowedContext(
                  captureWriteNotAllowedContext(
                    freshTaskEnvelope.data,
                    latestWorkspaceRef.current,
                    execError.message,
                  ),
                );
              }
              setDialogState(null);
            }
          }
          return;
        }

        await taskActionMutation.mutateAsync({
          action: dialogState.action,
          taskId: target.taskId,
        });
        if (generation === contextGenerationRef.current) {
          setDialogState(null);
          setActionNote('');
        }
      } catch (error) {
        if (generation === contextGenerationRef.current) {
          setStaleLifecycleNotice(
            error instanceof Error
              ? `Could not revalidate task state before executing action: ${error.message}`
              : 'Could not revalidate task state before executing action.',
          );
          setDialogState(null);
        }
      } finally {
        setRevalidatingTarget(false);
        submissionLockRef.current = false;
      }
      return;
    }

    setNoteValidationError(null);
    submissionLockRef.current = true;
    try {
      await taskActionMutation.mutateAsync({
        action: dialogState.action,
        taskId: task.id,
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
    if (
      currentDialog.action === 'cancel' ||
      currentDialog.action === 'resume' ||
      currentDialog.action === 'execute' ||
      currentDialog.action === 'replan' ||
      currentDialog.action === 'debug' ||
      currentDialog.action === 'enableWritesAndExecute'
    ) {
      return {
        ...LIFECYCLE_DIALOG_COPY[currentDialog.action],
        placeholder: 'Document the reason for this decision…',
        isReject: false,
        target: null as ApprovalTarget | null,
        lifecycleTarget:
          'target' in currentDialog ? currentDialog.target : (null as TaskLifecycleTarget | null),
      };
    }
    const copy = getApprovalCopy(currentDialog.target);
    if (currentDialog.action === 'reject') {
      return {
        title: copy.rejectDialogTitle,
        description: copy.rejectDialogDescription,
        confirmLabel: copy.rejectConfirmLabel,
        destructive: true,
        showNoteInput: true,
        placeholder: copy.rejectPlaceholder,
        isReject: true,
        target: currentDialog.target,
        lifecycleTarget: null as TaskLifecycleTarget | null,
      };
    }
    return {
      title: copy.approveDialogTitle,
      description: copy.approveDialogDescription,
      confirmLabel: copy.approveConfirmLabel,
      destructive: copy.approveDestructive,
      showNoteInput: true,
      placeholder: 'Document the reason for this decision…',
      isReject: false,
      target: currentDialog.target,
      lifecycleTarget: null as TaskLifecycleTarget | null,
    };
  })();

  const isAnyMutationPending =
    revalidatingTarget ||
    taskActionMutation.isPending ||
    executeTaskMutation.isPending ||
    updateProjectMutation.isPending;

  const isConflictError =
    taskActionMutation.isError &&
    isApiError(taskActionMutation.error) &&
    taskActionMutation.error.kind === 'CONFLICT' &&
    (taskActionMutation.error.code === 'APPROVAL_OUTDATED' ||
      taskActionMutation.error.code === 'INVALID_STATE');

  const isResumeConflictError =
    taskActionMutation.isError &&
    isApiError(taskActionMutation.error) &&
    taskActionMutation.error.kind === 'CONFLICT' &&
    taskActionMutation.error.code === 'RESUME_CONFLICT';

  const isWriteNotAllowedError =
    executeTaskMutation.isError &&
    isApiError(executeTaskMutation.error) &&
    executeTaskMutation.error.kind === 'CONFLICT' &&
    executeTaskMutation.error.code === 'WRITE_NOT_ALLOWED';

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
            {task.allowedActions.canExecute && (
              <Button
                size="sm"
                variant="primary"
                disabled={isAnyMutationPending}
                onClick={() => {
                  taskActionMutation.reset();
                  executeTaskMutation.reset();
                  updateProjectMutation.reset();
                  setStaleLifecycleNotice(null);
                  setPartialWriteOutcome(null);
                  setNoteValidationError(null);
                  setActionNote('');
                  setDialogState({
                    action: 'execute',
                    target: captureLifecycleTarget('execute', task, workspaceContext),
                  });
                }}
              >
                <Play aria-hidden="true" className="h-3.5 w-3.5" />
                Execute Plan
              </Button>
            )}
            {task.allowedActions.canResume && (
              <Button
                size="sm"
                variant="primary"
                disabled={isAnyMutationPending}
                onClick={() => {
                  taskActionMutation.reset();
                  setStaleLifecycleNotice(null);
                  setNoteValidationError(null);
                  setActionNote('');
                  setDialogState({ action: 'resume' });
                }}
              >
                <Play aria-hidden="true" className="h-3.5 w-3.5" />
                Resume Task
              </Button>
            )}
            {task.allowedActions.canDebug && (
              <Button
                size="sm"
                variant="secondary"
                disabled={isAnyMutationPending}
                onClick={() => {
                  taskActionMutation.reset();
                  setStaleLifecycleNotice(null);
                  setNoteValidationError(null);
                  setActionNote('');
                  setDialogState({
                    action: 'debug',
                    target: captureLifecycleTarget('debug', task, workspaceContext),
                  });
                }}
              >
                <Bug aria-hidden="true" className="h-3.5 w-3.5" />
                Debug Verification
              </Button>
            )}
            {task.allowedActions.canReplan && (
              <Button
                size="sm"
                variant="secondary"
                disabled={isAnyMutationPending}
                onClick={() => {
                  taskActionMutation.reset();
                  setStaleLifecycleNotice(null);
                  setNoteValidationError(null);
                  setActionNote('');
                  setDialogState({
                    action: 'replan',
                    target: captureLifecycleTarget('replan', task, workspaceContext),
                  });
                }}
              >
                <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                Replan Task
              </Button>
            )}
            {task.allowedActions.canCancel && (
              <Button
                size="sm"
                variant="danger"
                disabled={isAnyMutationPending}
                onClick={() => {
                  taskActionMutation.reset();
                  setStaleLifecycleNotice(null);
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

      {/* Highlighted ROLLBACK_INCOMPLETE alert per docs/api/frontend-integration.md §11 */}
      {task.failure?.code === 'ROLLBACK_INCOMPLETE' && (
        <div
          role="alert"
          className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]/45 p-4 text-[12px]"
        >
          <div className="flex items-start gap-2.5">
            <AlertCircle aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
            <div className="space-y-1.5">
              <p className="font-semibold text-[var(--dg-text-primary)]">
                Incomplete rollback — repository files were left modified on disk
              </p>
              <p className="whitespace-pre-wrap break-words text-[var(--dg-text-primary)]">
                {task.failure.message}
              </p>
              <p className="text-[var(--dg-text-secondary)]">
                Use <strong>Resume Task</strong> to finish the remaining write, or{' '}
                <strong>Replan Task</strong> to build a new plan starting from the current disk
                state.
              </p>
            </div>
          </div>
        </div>
      )}

      {/* Blocked stale lifecycle confirmation notice (P1-01) */}
      {staleLifecycleNotice && (
        <div
          role="alert"
          className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]/40 p-4 text-[12px]"
        >
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div className="space-y-1">
              <p className="font-semibold text-[var(--dg-text-primary)]">
                Action blocked — task or project context changed before sending request
              </p>
              <p className="whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
                {staleLifecycleNotice}
              </p>
            </div>
            <Button
              size="sm"
              variant="secondary"
              onClick={() => {
                setStaleLifecycleNotice(null);
                void taskQuery.refetch();
              }}
            >
              Reload Task
            </Button>
          </div>
        </div>
      )}

      {/* Explicit partial-success alert when PATCH project writes succeeded (or was already enabled) but POST execute failed */}
      {partialWriteOutcome && partialWriteOutcome.taskId === task.id && (
        <div
          role="alert"
          className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/45 p-4 text-[12px]"
        >
          <div className="space-y-1.5">
            <p className="font-semibold text-[var(--dg-text-primary)]">
              Partial outcome — repository writes are enabled on {partialWriteOutcome.projectName},
              but task execution did not start
              {partialWriteOutcome.errorCode ? ` (${partialWriteOutcome.errorCode})` : ''}
            </p>
            <p className="whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
              {partialWriteOutcome.writesAlreadyEnabled
                ? `Repository writes were already enabled on project "${partialWriteOutcome.projectName}" by another session. `
                : `Project "${partialWriteOutcome.projectName}" was updated to repositoryWriteAllowed: true. `}
              The follow-up execution request failed: {partialWriteOutcome.errorMessage}
            </p>
            <p className="text-[var(--dg-text-secondary)]">
              Write permission remains enabled at the project level (DocGen does not automatically
              revert it because project configuration and task execution are independent
              operations). Review the project write policy in{' '}
              <Link
                to={`/projects/${partialWriteOutcome.projectId}`}
                className="font-mono text-[var(--dg-accent)] hover:underline"
              >
                Project Context
              </Link>{' '}
              if you want to lock it back to <code className="font-mono">READ_ONLY</code>.
            </p>
          </div>
        </div>
      )}

      {/* Dedicated 409 WRITE_NOT_ALLOWED recovery bound strictly to the triggering task/project/plan */}
      {showWriteNotAllowedBanner && writeNotAllowedContext && (
        <div
          role="alert"
          className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/40 p-4 text-[12px]"
        >
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div className="space-y-1">
              <p className="font-semibold text-[var(--dg-text-primary)]">
                Repository writes are disabled for this project (WRITE_NOT_ALLOWED)
              </p>
              <p className="text-[var(--dg-text-secondary)]">
                {writeNotAllowedContext.errorMessage} Enabling repository writes updates the
                project-level policy on{' '}
                <span className="font-mono">{writeNotAllowedContext.projectName}</span> (and stays
                enabled after execution finishes or fails); individual file changes and deletions
                still require explicit approval.
              </p>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Button
                size="sm"
                variant="primary"
                disabled={isAnyMutationPending}
                onClick={() => {
                  updateProjectMutation.reset();
                  setStaleLifecycleNotice(null);
                  setPartialWriteOutcome(null);
                  setDialogState({
                    action: 'enableWritesAndExecute',
                    target: writeContextToLifecycleTarget(writeNotAllowedContext),
                  });
                }}
              >
                Enable Writes &amp; Retry Execute
              </Button>
            </div>
          </div>
        </div>
      )}

      {executeTaskMutation.isError && !isWriteNotAllowedError && !partialWriteOutcome && (
        <ErrorState
          title="Could not start task execution"
          error={executeTaskMutation.error}
          onRetry={() => void taskQuery.refetch()}
        />
      )}

      {updateProjectMutation.isError && (
        <ErrorState
          title="Could not enable repository writes — project remains unchanged"
          error={updateProjectMutation.error}
          onRetry={() => updateProjectMutation.reset()}
        />
      )}

      {isResumeConflictError && (
        <div
          role="alert"
          className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/40 p-4 text-[12px]"
        >
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div className="space-y-1">
              <p className="font-semibold text-[var(--dg-text-primary)]">
                Resume conflict — files written by this task changed on disk (RESUME_CONFLICT)
              </p>
              <p className="whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
                {taskActionMutation.error.message}
              </p>
              <p className="text-[var(--dg-text-secondary)]">
                Restore the modified files and retry <strong>Resume Task</strong>, or choose{' '}
                <strong>Replan Task</strong> to plan from the current disk state.
              </p>
            </div>
            {task.allowedActions.canReplan && (
              <Button
                size="sm"
                variant="secondary"
                onClick={() => {
                  taskActionMutation.reset();
                  setDialogState({
                    action: 'replan',
                    target: captureLifecycleTarget('replan', task, workspaceContext),
                  });
                }}
              >
                <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                Replan Task
              </Button>
            )}
          </div>
        </div>
      )}

      {taskActionMutation.isError && !isResumeConflictError && (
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
          disabled={isAnyMutationPending}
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

      {/* B7.2 / B7.3 Task Operations History (GET /api/v1/tasks/{taskId}/operations) */}
      <TaskOperationsHistorySection taskId={task.id} />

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
          pending={isAnyMutationPending}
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
                <p className="font-semibold">{staleCheck.heading}</p>
                <p className="mt-1 text-[var(--dg-text-secondary)]">{staleCheck.reason}</p>
              </div>
            )}

            {activeDialogCopy.target && (
              <ApprovalDialogSummary target={activeDialogCopy.target} />
            )}

            {activeDialogCopy.lifecycleTarget && (
              <div className="space-y-1.5 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px]">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-[var(--dg-text-muted)]">Project</span>
                  <span className="font-mono text-[var(--dg-text-primary)]">
                    {activeDialogCopy.lifecycleTarget.projectName} (
                    {activeDialogCopy.lifecycleTarget.projectId})
                  </span>
                </div>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-[var(--dg-text-muted)]">Task</span>
                  <span className="font-mono text-[var(--dg-text-primary)]">
                    {activeDialogCopy.lifecycleTarget.taskTitle} (
                    {activeDialogCopy.lifecycleTarget.taskId})
                  </span>
                </div>
                {activeDialogCopy.lifecycleTarget.planVersion !== null && (
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="text-[var(--dg-text-muted)]">Approved plan</span>
                    <span className="font-mono text-[var(--dg-text-primary)]">
                      v{activeDialogCopy.lifecycleTarget.planVersion}
                    </span>
                  </div>
                )}
                {activeDialogCopy.lifecycleTarget.action === 'enableWritesAndExecute' && (
                  <p className="mt-2 border-t border-[var(--dg-border-subtle)] pt-2 text-[11px] text-[var(--dg-text-secondary)]">
                    Scope: enables <code className="font-mono">repositoryWriteAllowed</code> for the
                    entire project — not limited to this task. If starting execution later fails,
                    write permission stays enabled until you change it in Project Context.
                  </p>
                )}
              </div>
            )}

            {activeDialogCopy.showNoteInput && (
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
            )}
          </div>
        </ConfirmDialog>
      )}
    </div>
  );
}
