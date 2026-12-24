import {
  AlertCircle,
  AlertTriangle,
  FileCode2,
  FileDiff as FileDiffIcon,
  ListChecks,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  Terminal,
  Trash2,
  Wrench,
  XCircle,
} from 'lucide-react';
import { ErrorState, LoadingState } from '@/components/feedback/StateViews';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Panel } from '@/components/ui/Panel';
import { formatShortTimestamp } from '@/lib/format';
import type {
  FileDiff,
  OperationFile,
  TaskDetail,
  TaskOperationDetail,
} from '@/types/domain';
import {
  getApprovalCopy,
  type ApprovalReadiness,
  type ApprovalTarget,
} from './approvalModel';

function operationFileTone(action: OperationFile['action']): NonNullable<BadgeProps['tone']> {
  switch (action) {
    case 'CREATE':
      return 'success';
    case 'MODIFY':
      return 'warning';
    case 'DELETE':
      return 'danger';
  }
}

/**
 * Renders unified diff text strictly as escaped plain text lines (never HTML),
 * applying subtle line-level styling for hunk headers (`@@`), additions (`+`), and removals (`-`).
 */
function UnifiedDiffBlock({ diff }: { diff: FileDiff }) {
  if (!diff.diff || diff.diff.trim().length === 0) {
    return (
      <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px] text-[var(--dg-text-muted)]">
        <p className="font-mono text-[11px] font-semibold text-[var(--dg-text-primary)]">
          {diff.path}
        </p>
        <p className="mt-1">
          No textual diff lines returned for this empty file (0 lines added, 0 lines removed).
        </p>
      </div>
    );
  }

  const lines = diff.diff.split('\n');
  return (
    <div className="overflow-hidden rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)]">
      <div className="flex items-center justify-between gap-2 border-b border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-3 py-1.5 font-mono text-[11px] text-[var(--dg-text-primary)]">
        <span className="truncate">{diff.path}</span>
        <span className="shrink-0 text-[var(--dg-text-muted)]">{lines.length} line(s)</span>
      </div>
      <pre className="max-h-80 overflow-x-auto overflow-y-auto p-3 font-mono text-[11px] leading-5">
        {lines.map((line, idx) => {
          const lineClass = line.startsWith('@@')
            ? 'text-[var(--dg-info)] bg-[var(--dg-bg-subtle)]/60'
            : line.startsWith('+')
              ? 'text-[var(--dg-success)] bg-[var(--dg-success-bg)]/35'
              : line.startsWith('-')
                ? 'text-[var(--dg-danger)] bg-[var(--dg-danger-bg)]/35'
                : 'text-[var(--dg-text-secondary)]';
          return (
            <div key={idx} className={`whitespace-pre px-1 ${lineClass}`}>
              {line || ' '}
            </div>
          );
        })}
      </pre>
    </div>
  );
}

function WarningsCallout({ warnings }: { warnings: string[] }) {
  if (warnings.length === 0) return null;
  return (
    <div
      role="status"
      className="rounded-[var(--dg-radius-md)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/40 p-3 text-[12px]"
    >
      <div className="flex items-center gap-1.5 font-semibold text-[var(--dg-text-primary)]">
        <AlertTriangle aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-warning)]" />
        <span>DocGen Warnings ({warnings.length})</span>
      </div>
      <ul className="mt-1.5 list-disc space-y-1 pl-5 text-[var(--dg-text-secondary)]">
        {warnings.map((warning, idx) => (
          <li key={idx} className="whitespace-pre-wrap break-words">
            {warning}
          </li>
        ))}
      </ul>
    </div>
  );
}

function ChangeSetReviewBody({ operation }: { operation: TaskOperationDetail }) {
  const createdCount = operation.files.filter((f) => f.action === 'CREATE').length;
  const modifiedCount = operation.files.filter((f) => f.action === 'MODIFY').length;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-2 text-[12px]">
        <Badge tone="warning" mono>
          CHANGE_SET
        </Badge>
        <Badge tone="neutral" mono>
          Operation #{operation.number}
        </Badge>
        {operation.stepIndex !== null && (
          <Badge tone="neutral" mono>
            Step #{operation.stepIndex}
          </Badge>
        )}
        {createdCount > 0 && (
          <Badge tone="success" mono>
            {createdCount} CREATE
          </Badge>
        )}
        {modifiedCount > 0 && (
          <Badge tone="warning" mono>
            {modifiedCount} MODIFY
          </Badge>
        )}
      </div>

      {operation.summary && (
        <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px]">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
              Model Summary (untrusted text — verify against diffs below)
            </span>
          </div>
          <p className="mt-1 whitespace-pre-wrap break-words text-[var(--dg-text-primary)]">
            {operation.summary}
          </p>
        </div>
      )}

      <WarningsCallout warnings={operation.warnings} />

      <div>
        <h3 className="mb-2 flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
          <FileCode2 aria-hidden="true" className="h-3.5 w-3.5" />
          Affected Files ({operation.files.length})
        </h3>
        <ul className="divide-y divide-[var(--dg-border-subtle)] rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] text-[12px]">
          {operation.files.map((file) => (
            <li
              key={`${file.action}-${file.path}`}
              className="flex flex-wrap items-center justify-between gap-2 px-3 py-2"
            >
              <div className="flex min-w-0 items-center gap-2">
                <Badge tone={operationFileTone(file.action)} mono>
                  {file.action}
                </Badge>
                <span className="truncate font-mono text-[var(--dg-text-primary)]">{file.path}</span>
              </div>
              <div className="flex shrink-0 items-center gap-2 font-mono text-[11px] tabular-nums">
                <span className="text-[var(--dg-success)]">+{file.added}</span>
                <span className="text-[var(--dg-danger)]">-{file.removed}</span>
              </div>
            </li>
          ))}
        </ul>
      </div>

      <div className="space-y-2.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h3 className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            <FileDiffIcon aria-hidden="true" className="h-3.5 w-3.5" />
            Unified Diffs ({operation.diffs.length})
          </h3>
          <span className="text-[11px] text-[var(--dg-text-muted)]">
            Shown directly from Backend (not logged or stored in browser)
          </span>
        </div>
        <div className="space-y-3">
          {operation.diffs.map((diff, idx) => (
            <UnifiedDiffBlock key={`${diff.path}-${idx}`} diff={diff} />
          ))}
        </div>
      </div>
    </div>
  );
}

function DeletionReviewBody({ operation }: { operation: TaskOperationDetail }) {
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-2 text-[12px]">
        <Badge tone="danger" mono>
          DELETION
        </Badge>
        <Badge tone="neutral" mono>
          Operation #{operation.number}
        </Badge>
        {operation.stepIndex !== null && (
          <Badge tone="neutral" mono>
            Step #{operation.stepIndex}
          </Badge>
        )}
      </div>

      <div
        role="alert"
        className="rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]/45 p-3 text-[12px]"
      >
        <div className="flex items-center gap-1.5 font-semibold text-[var(--dg-text-primary)]">
          <Trash2 aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
          <span>Destructive action: file deletion requested separately</span>
        </div>
        <p className="mt-1 text-[var(--dg-text-secondary)]">
          Approving permanently deletes the listed file(s) from the local repository. Rejecting
          leaves these files untouched and lets the task continue without deleting them.
        </p>
      </div>

      {operation.summary && (
        <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px]">
          <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            Model Summary (untrusted text)
          </span>
          <p className="mt-1 whitespace-pre-wrap break-words text-[var(--dg-text-primary)]">
            {operation.summary}
          </p>
        </div>
      )}

      <WarningsCallout warnings={operation.warnings} />

      <div>
        <h3 className="mb-2 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
          Files to Delete ({operation.files.length})
        </h3>
        <ul className="divide-y divide-[var(--dg-border-subtle)] rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-bg-canvas)] text-[12px]">
          {operation.files.map((file) => (
            <li
              key={file.path}
              className="flex flex-wrap items-center justify-between gap-2 px-3 py-2"
            >
              <div className="flex min-w-0 items-center gap-2">
                <Badge tone="danger" mono>
                  DELETE
                </Badge>
                <span className="truncate font-mono text-[var(--dg-text-primary)]">{file.path}</span>
              </div>
              <span className="font-mono text-[11px] tabular-nums text-[var(--dg-danger)]">
                -{file.removed}
              </span>
            </li>
          ))}
        </ul>
      </div>

      {operation.diffs.length > 0 && (
        <div className="space-y-2.5">
          <h3 className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            Removed Content Preview ({operation.diffs.length})
          </h3>
          {operation.diffs.map((diff, idx) => (
            <UnifiedDiffBlock key={`${diff.path}-${idx}`} diff={diff} />
          ))}
        </div>
      )}
    </div>
  );
}

function CommandReviewBody({ operation }: { operation: TaskOperationDetail }) {
  const command = operation.command!;
  const isVerification = operation.stepIndex === null;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-2 text-[12px]">
        <Badge tone="info" mono>
          COMMAND
        </Badge>
        <Badge tone="neutral" mono>
          Operation #{operation.number}
        </Badge>
        <Badge tone="neutral" mono>
          {command.name}
        </Badge>
        {isVerification ? (
          <Badge tone="info" mono>
            VERIFICATION PHASE
          </Badge>
        ) : (
          <Badge tone="neutral" mono>
            Step #{operation.stepIndex}
          </Badge>
        )}
      </div>

      <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h3 className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            <Terminal aria-hidden="true" className="h-3.5 w-3.5" />
            Declared Command Line (Read-Only)
          </h3>
          <span className="text-[11px] text-[var(--dg-text-muted)]">
            Executed directly without a shell · Cannot be modified in the GUI
          </span>
        </div>
        <pre
          aria-label="Declared command line"
          className="mt-2 overflow-x-auto rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-3 py-2 font-mono text-[12px] text-[var(--dg-text-primary)]"
        >
          {command.line.join(' ')}
        </pre>

        <div className="mt-3">
          <p className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            Exact Argument Vector ({command.line.length} token(s))
          </p>
          <ol className="mt-1.5 flex flex-wrap gap-1.5" aria-label="Command argument tokens">
            {command.line.map((arg, idx) => (
              <li
                key={idx}
                className="rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-2 py-0.5 font-mono text-[11px] text-[var(--dg-text-primary)]"
              >
                <span className="mr-1 text-[var(--dg-text-muted)]">[{idx}]</span>
                {arg}
              </li>
            ))}
          </ol>
        </div>

        <dl className="mt-3 grid grid-cols-1 gap-2 border-t border-[var(--dg-border-subtle)] pt-3 text-[12px] sm:grid-cols-3">
          <div>
            <dt className="text-[11px] text-[var(--dg-text-muted)]">Declared Name</dt>
            <dd className="font-mono text-[var(--dg-text-primary)]">{command.name}</dd>
          </div>
          <div>
            <dt className="text-[11px] text-[var(--dg-text-muted)]">Timeout Limit</dt>
            <dd className="font-mono tabular-nums text-[var(--dg-text-primary)]">
              {command.timeoutSeconds}s
            </dd>
          </div>
          <div>
            <dt className="text-[11px] text-[var(--dg-text-muted)]">Pre-approved</dt>
            <dd className="font-mono text-[var(--dg-text-primary)]">
              {command.preapproved
                ? 'Yes (pre-approved by project policy)'
                : 'No (requires approval)'}
            </dd>
          </div>
        </dl>
      </div>

      {operation.summary && (
        <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px]">
          <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            Context / Summary
          </span>
          <p className="mt-1 whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
            {operation.summary}
          </p>
        </div>
      )}

      <WarningsCallout warnings={operation.warnings} />

      {operation.output !== null && (
        <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px]">
          <div className="flex items-center justify-between gap-2">
            <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
              Command Output
            </span>
            {operation.outputCut && (
              <Badge tone="warning" mono>
                OUTPUT TRUNCATED
              </Badge>
            )}
          </div>
          <pre className="mt-2 max-h-48 overflow-auto font-mono text-[11px] text-[var(--dg-text-secondary)]">
            {operation.output}
          </pre>
        </div>
      )}
    </div>
  );
}

function CorrectionReviewBody({ operation }: { operation: TaskOperationDetail }) {
  const correction = operation.correction!;
  const isVerification = correction.source === 'VERIFICATION';

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-2 text-[12px]">
        <Badge tone="info" mono>
          CORRECTION
        </Badge>
        <Badge tone="neutral" mono>
          Operation #{operation.number}
        </Badge>
        <Badge tone={isVerification ? 'danger' : 'warning'} mono>
          SOURCE: {correction.source}
        </Badge>
        <Badge tone="neutral" mono>
          NO DIFF YET · ADDS STEP ONLY
        </Badge>
      </div>

      <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3.5 text-[12px] space-y-3">
        <div>
          <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            Proposed Additional Step (model-authored text)
          </span>
          <h3 className="mt-1 text-[14px] font-semibold text-[var(--dg-text-primary)]">
            {correction.title}
          </h3>
        </div>

        <div className="border-t border-[var(--dg-border-subtle)] pt-2.5">
          <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            Diagnosed Cause ({isVerification ? 'from Verification / Debugger' : 'from Review / Reviewer'})
          </span>
          <p className="mt-1 whitespace-pre-wrap break-words text-[var(--dg-text-primary)]">
            {correction.cause}
          </p>
        </div>

        <div className="border-t border-[var(--dg-border-subtle)] pt-2.5">
          <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            Proposed Correction Description
          </span>
          <p className="mt-1 whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
            {correction.description}
          </p>
        </div>

        <div className="border-t border-[var(--dg-border-subtle)] pt-2.5">
          <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            Related Files ({correction.files.length})
          </span>
          {correction.files.length === 0 ? (
            <p className="mt-1 text-[var(--dg-text-muted)]">
              No specific file paths were listed in this correction proposal.
            </p>
          ) : (
            <ul className="mt-1.5 flex flex-wrap gap-1.5">
              {correction.files.map((filePath) => (
                <li
                  key={filePath}
                  className="rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-2 py-0.5 font-mono text-[11px] text-[var(--dg-text-primary)]"
                >
                  {filePath}
                </li>
              ))}
            </ul>
          )}
        </div>
      </div>

      <WarningsCallout warnings={operation.warnings} />

      <div className="grid grid-cols-1 gap-3 md:grid-cols-2 text-[12px]">
        <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
          <p className="flex items-center gap-1.5 font-semibold text-[var(--dg-text-primary)]">
            <Wrench aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-info)]" />
            If you approve this correction
          </p>
          <p className="mt-1 text-[var(--dg-text-secondary)]">
            Adds one new <span className="font-mono">CORRECTION</span> step to the execution.{' '}
            <strong>No files are modified now</strong> — there is no file diff attached to this
            proposal. Subsequent file changes and deletions still require individual approval.
            Declared commands follow your configured authorization policy, including any commands
            you have already pre-approved.
          </p>
        </div>

        <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/30 p-3">
          <p className="flex items-center gap-1.5 font-semibold text-[var(--dg-text-primary)]">
            <AlertTriangle aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-warning)]" />
            If you reject this correction
          </p>
          <p className="mt-1 text-[var(--dg-text-secondary)]">
            {isVerification
              ? 'Refusing this verification correction ends the task in FAILED (VALIDATION_FAILED) without modifying any files. You can fix files manually and call resume or debug.'
              : 'Refusing this review correction ends the task in COMPLETED without adding the correction step, leaving the review findings open.'}
          </p>
        </div>
      </div>
    </div>
  );
}

export interface PendingApprovalPanelProps {
  task: TaskDetail;
  readiness: ApprovalReadiness;
  onApproveClick: (target: ApprovalTarget) => void;
  onRejectClick: (target: ApprovalTarget) => void;
  onRetryOperation: () => void;
  onReloadTask: () => void;
  disabled?: boolean;
}

/**
 * Dedicated review surface shown on TaskDetailPage whenever `task.status === 'WAITING_APPROVAL'`.
 * Enforces explicit informed consent by distinguishing PLAN vs OPERATION (`CHANGE_SET`,
 * `DELETION`, `COMMAND`, `CORRECTION`) and failing closed on missing, mismatched, failed, or
 * unsupported operation types.
 */
export function PendingApprovalPanel({
  task,
  readiness,
  onApproveClick,
  onRejectClick,
  onRetryOperation,
  onReloadTask,
  disabled = false,
}: PendingApprovalPanelProps) {
  if (readiness.status === 'NONE') {
    return null;
  }

  if (readiness.status === 'LOADING_OPERATION') {
    return (
      <Panel
        title={`Pending Operation Approval (#${readiness.version})`}
        subtitle="Fetching full operation details from Backend before enabling decisions"
        action={<ShieldAlert aria-hidden="true" className="h-4 w-4 text-[var(--dg-warning)]" />}
      >
        <div className="space-y-3">
          <LoadingState label={`Loading details for Operation #${readiness.version}…`} />
          <div className="flex flex-wrap items-center justify-end gap-2 border-t border-[var(--dg-border-subtle)] pt-3">
            <Button size="sm" variant="secondary" disabled>
              <XCircle aria-hidden="true" className="h-3.5 w-3.5" />
              Reject Operation
            </Button>
            <Button size="sm" variant="primary" disabled>
              <ShieldCheck aria-hidden="true" className="h-3.5 w-3.5" />
              Approve Operation
            </Button>
          </div>
        </div>
      </Panel>
    );
  }

  if (readiness.status === 'OPERATION_LOAD_FAILED') {
    return (
      <Panel
        title={`Pending Operation Approval (#${readiness.version}) — Blocked`}
        subtitle="Approval is blocked until operation details can be loaded and reviewed"
        action={<ShieldAlert aria-hidden="true" className="h-4 w-4 text-[var(--dg-danger)]" />}
      >
        <div className="space-y-3">
          <div
            role="alert"
            className="rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]/40 p-3 text-[12px] text-[var(--dg-text-primary)]"
          >
            Cannot authorize Operation #{readiness.version} because its details could not be loaded
            from <span className="font-mono">GET /api/v1/tasks/{task.id}/operations/{readiness.version}</span>.
            Decisions are disabled until you can inspect what the Backend is requesting.
          </div>
          <ErrorState
            title={`Could not load Operation #${readiness.version}`}
            error={readiness.error}
            onRetry={onRetryOperation}
          />
          <div className="flex flex-wrap items-center justify-end gap-2 border-t border-[var(--dg-border-subtle)] pt-3">
            <Button size="sm" variant="secondary" disabled>
              <XCircle aria-hidden="true" className="h-3.5 w-3.5" />
              Reject Operation
            </Button>
            <Button size="sm" variant="primary" disabled>
              <ShieldCheck aria-hidden="true" className="h-3.5 w-3.5" />
              Approve Operation
            </Button>
          </div>
        </div>
      </Panel>
    );
  }

  if (readiness.status === 'UNSUPPORTED_OPERATION') {
    return (
      <Panel
        title={`Unsupported Operation Kind (${readiness.operationKind}) — Approval Blocked`}
        subtitle={`Operation #${readiness.version} cannot be safely reviewed in this GUI version`}
        action={<ShieldAlert aria-hidden="true" className="h-4 w-4 text-[var(--dg-danger)]" />}
      >
        <div className="space-y-3 text-[12px]">
          <div
            role="alert"
            className="rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]/45 p-3.5"
          >
            <div className="flex items-center gap-2 font-semibold text-[var(--dg-text-primary)]">
              <AlertCircle aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
              <span>Decision blocked: unsupported operation type &ldquo;{readiness.operationKind}&rdquo;</span>
            </div>
            <p className="mt-1.5 text-[var(--dg-text-secondary)]">{readiness.reason}</p>
            <p className="mt-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
              Inspect via CLI: docgen operation show {task.id} {readiness.version}
            </p>
          </div>
          {readiness.operation.summary && (
            <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
              <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                Raw Summary Reported by Backend
              </span>
              <p className="mt-1 whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
                {readiness.operation.summary}
              </p>
            </div>
          )}
          <div className="flex flex-wrap items-center justify-end gap-2 border-t border-[var(--dg-border-subtle)] pt-3">
            <Button size="sm" variant="secondary" disabled>
              <XCircle aria-hidden="true" className="h-3.5 w-3.5" />
              Reject Operation
            </Button>
            <Button size="sm" variant="primary" disabled>
              <ShieldCheck aria-hidden="true" className="h-3.5 w-3.5" />
              Approve Operation
            </Button>
          </div>
        </div>
      </Panel>
    );
  }

  if (readiness.status === 'INCONSISTENT_OPERATION') {
    return (
      <Panel
        title={`Incomplete or Inconsistent Operation Details (#${readiness.version}) — Approval Blocked`}
        subtitle="File and diff details do not satisfy the contract required for safe authorization"
        action={<ShieldAlert aria-hidden="true" className="h-4 w-4 text-[var(--dg-danger)]" />}
      >
        <div className="space-y-3 text-[12px]">
          <div
            role="alert"
            className="rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]/45 p-3.5"
          >
            <div className="flex items-center gap-2 font-semibold text-[var(--dg-text-primary)]">
              <AlertCircle aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
              <span>
                Decision blocked: cannot verify complete file diffs for {readiness.operationKind}{' '}
                Operation #{readiness.version}
              </span>
            </div>
            <p className="mt-1.5 text-[var(--dg-text-secondary)]">{readiness.reason}</p>
            <p className="mt-2 text-[11px] text-[var(--dg-text-muted)]">
              Reload the operation details to check whether complete diffs are now available, or
              cancel the task if you do not wish to proceed.
            </p>
          </div>
          <div className="flex flex-wrap items-center justify-between gap-2 border-t border-[var(--dg-border-subtle)] pt-3">
            <Button size="sm" variant="secondary" onClick={onRetryOperation}>
              <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
              Reload Operation Details
            </Button>
            <div className="flex items-center gap-2">
              <Button size="sm" variant="secondary" disabled>
                <XCircle aria-hidden="true" className="h-3.5 w-3.5" />
                Reject Operation
              </Button>
              <Button size="sm" variant="primary" disabled>
                <ShieldCheck aria-hidden="true" className="h-3.5 w-3.5" />
                Approve Operation
              </Button>
            </div>
          </div>
        </div>
      </Panel>
    );
  }

  if (readiness.status === 'MISSING_METADATA' || readiness.status === 'OPERATION_MISMATCH') {
    return (
      <Panel
        title="Pending Approval — Verification Required (Decisions Blocked)"
        subtitle="Required approval metadata is missing or out of sync with the task state"
        action={<ShieldAlert aria-hidden="true" className="h-4 w-4 text-[var(--dg-danger)]" />}
      >
        <div className="space-y-3 text-[12px]">
          <div
            role="alert"
            className="rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]/45 p-3.5"
          >
            <p className="font-semibold text-[var(--dg-text-primary)]">
              Approval and rejection are disabled until complete details are verified
            </p>
            <p className="mt-1 text-[var(--dg-text-secondary)]">{readiness.reason}</p>
          </div>
          <div className="flex flex-wrap items-center justify-between gap-2 border-t border-[var(--dg-border-subtle)] pt-3">
            <Button size="sm" variant="secondary" onClick={onReloadTask}>
              <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
              Reload Task &amp; Pending Approval
            </Button>
            <div className="flex items-center gap-2">
              <Button size="sm" variant="secondary" disabled>
                <XCircle aria-hidden="true" className="h-3.5 w-3.5" />
                Reject Decision
              </Button>
              <Button size="sm" variant="primary" disabled>
                <ShieldCheck aria-hidden="true" className="h-3.5 w-3.5" />
                Approve Decision
              </Button>
            </div>
          </div>
        </div>
      </Panel>
    );
  }

  // READY — render full contextual review surface
  const { target } = readiness;
  const copy = getApprovalCopy(target);
  const requestedAt = task.pendingApproval?.requestedAt;

  const panelTitle =
    target.kind === 'PLAN'
      ? `Pending Plan Approval — Plan v${target.version}`
      : target.operationKind === 'CHANGE_SET'
        ? `Pending File Changes Approval — Operation #${target.version}`
        : target.operationKind === 'DELETION'
          ? `Pending File Deletion Approval — Operation #${target.version}`
          : target.operationKind === 'COMMAND'
            ? `Pending Command Execution Approval — Operation #${target.version}`
            : `Pending Correction Step Approval — Operation #${target.version}`;

  const panelSubtitle =
    requestedAt
      ? `Waiting for explicit human decision since ${formatShortTimestamp(requestedAt)}`
      : 'Waiting for explicit human decision';

  return (
    <Panel
      title={panelTitle}
      subtitle={panelSubtitle}
      action={
        <Badge
          tone={
            target.kind === 'OPERATION' && target.operationKind === 'DELETION'
              ? 'danger'
              : 'warning'
          }
          mono
        >
          {copy.targetBadgeLabel}
        </Badge>
      }
    >
      <div className="space-y-4">
        {target.kind === 'PLAN' ? (
          <div className="space-y-3 text-[12px]">
            <div className="flex flex-wrap items-center gap-2">
              <Badge tone="info" mono>
                PLAN
              </Badge>
              <Badge tone="neutral" mono>
                Version v{target.version}
              </Badge>
              <Badge tone="neutral" mono>
                {target.stepCount} step(s)
              </Badge>
            </div>
            <p className="text-[13px] text-[var(--dg-text-primary)]">{target.planSummary}</p>
            <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[var(--dg-text-secondary)]">
              <span className="flex items-center gap-1.5 font-medium text-[var(--dg-text-primary)]">
                <ListChecks aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-info)]" />
                Scope of plan approval
              </span>
              <p className="mt-1">
                Approving Plan v{target.version} authorizes the planned workflow only. File changes
                and deletions still require individual approval before anything is written or
                removed. Declared commands follow your configured authorization policy — commands
                you have already pre-approved may run without prompting again, while other declared
                commands require approval.
              </p>
            </div>
          </div>
        ) : target.operationKind === 'CHANGE_SET' ? (
          <ChangeSetReviewBody operation={target.operation} />
        ) : target.operationKind === 'DELETION' ? (
          <DeletionReviewBody operation={target.operation} />
        ) : target.operationKind === 'COMMAND' ? (
          <CommandReviewBody operation={target.operation} />
        ) : (
          <CorrectionReviewBody operation={target.operation} />
        )}

        <div className="flex flex-wrap items-center justify-end gap-2 border-t border-[var(--dg-border-subtle)] pt-3">
          <Button
            size="sm"
            variant="secondary"
            disabled={disabled}
            onClick={() => onRejectClick(target)}
          >
            <XCircle aria-hidden="true" className="h-3.5 w-3.5" />
            {copy.rejectButtonLabel}
          </Button>
          <Button
            size="sm"
            variant={copy.approveDestructive ? 'danger' : 'primary'}
            disabled={disabled}
            onClick={() => onApproveClick(target)}
          >
            <ShieldCheck aria-hidden="true" className="h-3.5 w-3.5" />
            {copy.approveButtonLabel}
          </Button>
        </div>
      </div>
    </Panel>
  );
}

/**
 * Compact summary card rendered inside `ConfirmDialog` so the user verifies the exact
 * target identity (taskId, executionId, version/operation number, files, command line,
 * or correction origin) at the moment of confirmation.
 */
export function ApprovalDialogSummary({ target }: { target: ApprovalTarget }) {
  if (target.kind === 'PLAN') {
    return (
      <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px] space-y-1.5">
        <div className="flex items-center justify-between gap-2">
          <Badge tone="info" mono>
            PLAN · v{target.version}
          </Badge>
          <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">
            {target.stepCount} step(s)
          </span>
        </div>
        <p className="font-mono text-[11px] text-[var(--dg-text-muted)]">
          Task: {target.taskId}
        </p>
        <p className="text-[var(--dg-text-secondary)]">{target.planSummary}</p>
      </div>
    );
  }

  const op = target.operation;
  return (
    <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px] space-y-2">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Badge
          tone={target.operationKind === 'DELETION' ? 'danger' : 'warning'}
          mono
        >
          OPERATION #{op.number} · {target.operationKind}
        </Badge>
        {op.stepIndex !== null && (
          <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">
            Step #{op.stepIndex}
          </span>
        )}
      </div>
      <p className="font-mono text-[11px] text-[var(--dg-text-muted)]">
        Task: {target.taskId} · Execution: {target.executionId}
      </p>

      {(target.operationKind === 'CHANGE_SET' || target.operationKind === 'DELETION') && (
        <ul className="space-y-1 font-mono text-[11px] text-[var(--dg-text-secondary)]">
          {op.files.slice(0, 6).map((file) => (
            <li key={`${file.action}-${file.path}`} className="truncate">
              [{file.action}] {file.path} (+{file.added}/-{file.removed})
            </li>
          ))}
          {op.files.length > 6 && (
            <li className="text-[var(--dg-text-muted)]">
              …and {op.files.length - 6} more file(s)
            </li>
          )}
        </ul>
      )}

      {target.operationKind === 'COMMAND' && op.command && (
        <div className="space-y-1">
          <p className="font-mono text-[11px] text-[var(--dg-text-primary)] break-all">
            {op.command.line.join(' ')}
          </p>
          <p className="text-[11px] text-[var(--dg-text-muted)]">
            Command: {op.command.name} · Timeout: {op.command.timeoutSeconds}s
          </p>
        </div>
      )}

      {target.operationKind === 'CORRECTION' && op.correction && (
        <div className="space-y-1">
          <p className="font-medium text-[var(--dg-text-primary)]">{op.correction.title}</p>
          <p className="text-[11px] text-[var(--dg-text-muted)]">
            Origin: {op.correction.source} · Files: {op.correction.files.length}
          </p>
        </div>
      )}
    </div>
  );
}
