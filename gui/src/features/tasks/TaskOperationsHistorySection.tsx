import { ChevronDown, ChevronRight, FileDiff, Layers, Terminal, Wrench } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { EmptyState, ErrorState, LoadingState } from '@/components/feedback/StateViews';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Panel } from '@/components/ui/Panel';
import { useTaskOperationDetail, useTaskOperations } from '@/hooks/useTasks';
import { formatDurationMs, formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import type { TaskOperation } from '@/types/domain';

function operationStatusTone(status: string): NonNullable<BadgeProps['tone']> {
  switch (status) {
    case 'DONE':
      return 'success';
    case 'WAITING_APPROVAL':
    case 'OUTDATED':
      return 'warning';
    case 'APPROVED':
    case 'RUNNING':
    case 'PROPOSED':
      return 'info';
    case 'REJECTED':
    case 'FAILED':
      return 'danger';
    default:
      return 'neutral';
  }
}

function operationKindTone(kind: string): NonNullable<BadgeProps['tone']> {
  switch (kind) {
    case 'DELETION':
      return 'danger';
    case 'CHANGE_SET':
      return 'warning';
    case 'COMMAND':
    case 'CORRECTION':
      return 'info';
    default:
      return 'neutral';
  }
}

function OperationDetailDrawer({
  taskId,
  operationNumber,
}: {
  taskId: string;
  operationNumber: number;
}) {
  const detailQuery = useTaskOperationDetail(taskId, operationNumber);

  if (detailQuery.isPending) {
    return (
      <div className="mt-2 border-t border-[var(--dg-border-subtle)] pt-2">
        <LoadingState label={`Loading Operation #${operationNumber} details…`} />
      </div>
    );
  }

  if (detailQuery.isError) {
    return (
      <div className="mt-2 border-t border-[var(--dg-border-subtle)] pt-2">
        <ErrorState
          title={`Could not load Operation #${operationNumber} details`}
          error={detailQuery.error}
          onRetry={() => void detailQuery.refetch()}
        />
      </div>
    );
  }

  const detail = detailQuery.data.data;

  return (
    <div className="mt-3 space-y-3 border-t border-[var(--dg-border-subtle)] pt-3 text-[12px]">
      {detail.warnings.length > 0 && (
        <div className="rounded-[var(--dg-radius-sm)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/35 p-2.5">
          <p className="font-semibold text-[var(--dg-text-primary)]">
            DocGen Warnings ({detail.warnings.length})
          </p>
          <ul className="mt-1 list-disc space-y-0.5 pl-4 text-[var(--dg-text-secondary)]">
            {detail.warnings.map((warning, idx) => (
              <li key={idx} className="whitespace-pre-wrap break-words">
                {warning}
              </li>
            ))}
          </ul>
        </div>
      )}

      {detail.diffs.length > 0 && (
        <div className="space-y-2">
          <p className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            Recorded Unified Diffs ({detail.diffs.length}) · plain text (not stored in browser)
          </p>
          {detail.diffs.map((entry, idx) => (
            <div
              key={`${entry.path}-${idx}`}
              className="overflow-hidden rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)]"
            >
              <div className="border-b border-[var(--dg-border-subtle)] px-2.5 py-1 font-mono text-[11px] text-[var(--dg-text-primary)]">
                {entry.path}
              </div>
              <pre className="max-h-56 overflow-auto p-2.5 font-mono text-[11px] leading-5 text-[var(--dg-text-secondary)]">
                {entry.diff || '(empty file — no textual diff lines)'}
              </pre>
            </div>
          ))}
        </div>
      )}

      {detail.command && (
        <div className="space-y-2">
          <p className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
            Declared Command (Read-Only)
          </p>
          <pre className="overflow-x-auto rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-2.5 py-1.5 font-mono text-[11px] text-[var(--dg-text-primary)]">
            {detail.command.line.join(' ')}
          </pre>
          <div className="flex flex-wrap gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
            <span>timeout: {detail.command.timeoutSeconds}s</span>
            {detail.command.outcome && <span>· outcome: {detail.command.outcome}</span>}
            {detail.command.exitCode !== null && <span>· exitCode: {detail.command.exitCode}</span>}
            {detail.command.durationMillis !== null && (
              <span>· duration: {formatDurationMs(detail.command.durationMillis)}</span>
            )}
          </div>
          {detail.command.exitCode === 0 && (
            <p className="text-[11px] text-[var(--dg-text-muted)]">
              Note: exit code 0 reflects the repository state at the time this command ran, not a
              guarantee about subsequent edits on disk.
            </p>
          )}
          {detail.output !== null && (
            <div className="overflow-hidden rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)]">
              <div className="flex items-center justify-between gap-2 border-b border-[var(--dg-border-subtle)] px-2.5 py-1 text-[11px] text-[var(--dg-text-muted)]">
                <span>Command Output</span>
                {detail.outputCut && (
                  <Badge tone="warning" mono>
                    OUTPUT TRUNCATED
                  </Badge>
                )}
              </div>
              <pre className="max-h-56 overflow-auto p-2.5 font-mono text-[11px] leading-5 text-[var(--dg-text-secondary)]">
                {detail.output}
              </pre>
            </div>
          )}
        </div>
      )}

      {detail.correction && (
        <div className="space-y-1.5 rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-2.5">
          <div className="flex flex-wrap items-center gap-1.5">
            <Badge tone={detail.correction.source === 'VERIFICATION' ? 'danger' : 'warning'} mono>
              SOURCE: {detail.correction.source}
            </Badge>
            <span className="font-semibold text-[var(--dg-text-primary)]">
              {detail.correction.title}
            </span>
          </div>
          <p className="whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
            <strong className="text-[var(--dg-text-primary)]">Cause:</strong>{' '}
            {detail.correction.cause}
          </p>
          <p className="whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
            {detail.correction.description}
          </p>
        </div>
      )}
    </div>
  );
}

function OperationRow({ taskId, operation }: { taskId: string; operation: TaskOperation }) {
  const [expanded, setExpanded] = useState(false);

  return (
    <li className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px]">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5">
          <span className="font-mono font-semibold text-[var(--dg-text-primary)]">
            Operation #{operation.number}
          </span>
          <Badge tone={operationKindTone(operation.kind)} mono>
            {operation.kind}
          </Badge>
          <Badge tone={operationStatusTone(operation.status)} mono>
            {operation.status}
          </Badge>
          {operation.stepIndex !== null ? (
            <Badge tone="neutral" mono>
              Step #{operation.stepIndex}
            </Badge>
          ) : (
            <Badge tone="neutral" mono>
              VERIFICATION / POST-STEP
            </Badge>
          )}
          <Link
            to={`/executions/${encodeURIComponent(operation.executionId)}`}
            className="font-mono text-[11px] text-[var(--dg-accent)] hover:underline"
          >
            exec {operation.executionId.slice(0, 8)}
          </Link>
        </div>
        <div className="flex items-center gap-2">
          <span className="font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
            {formatShortTimestamp(operation.finishedAt ?? operation.decidedAt ?? operation.createdAt)}
          </span>
          <Button
            size="sm"
            variant="ghost"
            aria-expanded={expanded}
            onClick={() => setExpanded((prev) => !prev)}
          >
            {expanded ? (
              <ChevronDown aria-hidden="true" className="h-3.5 w-3.5" />
            ) : (
              <ChevronRight aria-hidden="true" className="h-3.5 w-3.5" />
            )}
            {expanded ? 'Hide Details' : 'Inspect Details'}
          </Button>
        </div>
      </div>

      {operation.summary && (
        <p className="mt-1.5 whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
          {operation.summary}
        </p>
      )}

      {operation.files.length > 0 && (
        <div className="mt-1.5 flex flex-wrap items-center gap-1.5">
          <FileDiff aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-text-muted)]" />
          {operation.files.map((file) => (
            <span
              key={`${file.action}-${file.path}`}
              className="rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-1.5 py-0.5 font-mono text-[11px] text-[var(--dg-text-secondary)]"
            >
              {file.action} {file.path} (+{file.added}/-{file.removed})
            </span>
          ))}
        </div>
      )}

      {operation.command && (
        <div className="mt-1.5 flex flex-wrap items-center gap-1.5 font-mono text-[11px] text-[var(--dg-text-secondary)]">
          <Terminal aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-text-muted)]" />
          <span>{operation.command.name}:</span>
          <code className="rounded bg-[var(--dg-bg-surface)] px-1.5 py-0.5 text-[var(--dg-text-primary)]">
            {operation.command.line.join(' ')}
          </code>
          {operation.command.exitCode !== null && (
            <Badge tone={operation.command.exitCode === 0 ? 'neutral' : 'danger'} mono>
              exit {operation.command.exitCode}
            </Badge>
          )}
        </div>
      )}

      {operation.correction && (
        <div className="mt-1.5 flex flex-wrap items-center gap-1.5 text-[11px] text-[var(--dg-text-secondary)]">
          <Wrench aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-text-muted)]" />
          <span>
            {operation.correction.source}: {operation.correction.title}
          </span>
        </div>
      )}

      {/* Per docs/api/frontend-integration.md §11: `comment` is user-authored ONLY when status === 'REJECTED';
          for all other statuses (e.g., OUTDATED or FAILED after cancellation), DocGen wrote the note. */}
      {operation.comment && (
        <p className="mt-1.5 whitespace-pre-wrap break-words rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-2.5 py-1.5 text-[11px] text-[var(--dg-text-secondary)]">
          <strong className="text-[var(--dg-text-primary)]">
            {operation.status === 'REJECTED' ? 'User rejection comment:' : 'DocGen note:'}
          </strong>{' '}
          {operation.comment}
        </p>
      )}

      {expanded && <OperationDetailDrawer taskId={taskId} operationNumber={operation.number} />}
    </li>
  );
}

/**
 * Displays the chronological list of operations recorded for a task (`GET /api/v1/tasks/{taskId}/operations`)
 * with on-demand detail inspection (`GET /api/v1/tasks/{taskId}/operations/{number}`).
 */
export function TaskOperationsHistorySection({ taskId }: { taskId: string }) {
  const operationsQuery = useTaskOperations(taskId);
  const isUnsupportedEndpoint =
    operationsQuery.isError &&
    isApiError(operationsQuery.error) &&
    (operationsQuery.error.kind === 'NOT_FOUND' || operationsQuery.error.status === 405);

  const operations = operationsQuery.data?.data ?? [];

  return (
    <Panel
      title="Operations"
      subtitle={
        operations.length > 0
          ? `${operations.length} operation(s) recorded across task executions`
          : 'File changes, deletions, declared commands, and correction proposals'
      }
      action={<Layers aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
    >
      {operationsQuery.isPending ? (
        <LoadingState label="Loading task operations…" />
      ) : isUnsupportedEndpoint ? (
        <EmptyState
          title="Operations endpoint unavailable on this Backend version"
          description="Task operations (GET /api/v1/tasks/{taskId}/operations) require DocGen API 0.6.0-draft or newer."
        />
      ) : operationsQuery.isError ? (
        <ErrorState
          title="Could not load task operations"
          error={operationsQuery.error}
          onRetry={() => void operationsQuery.refetch()}
        />
      ) : operations.length === 0 ? (
        <EmptyState
          title="No operations recorded yet"
          description="Proposed file changes, deletions, commands, and corrections appear here once an approved plan begins execution."
        />
      ) : (
        <ol className="space-y-2.5" aria-label="Task operations list">
          {operations.map((operation) => (
            <OperationRow key={operation.id} taskId={taskId} operation={operation} />
          ))}
        </ol>
      )}
    </Panel>
  );
}
