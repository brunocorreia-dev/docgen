import {
  AlertCircle,
  ArrowDownToLine,
  ArrowLeft,
  CheckCircle2,
  ListChecks,
  Radio,
  RefreshCw,
  Terminal,
  WifiOff,
  WrapText,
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
import { ExecutionStatusBadge } from '@/components/shared/ExecutionStatusBadge';
import { PageHeader } from '@/components/shared/PageHeader';
import { StatusDot } from '@/components/shared/StatusDot';
import { Alert } from '@/components/ui/Alert';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import { useExecutionDetail, useSynchronizedExecutionLogs } from '@/hooks/useExecutions';
import { formatDurationMs, formatShortTimestamp } from '@/lib/format';
import { useUiPreferences } from '@/preferences/useUiPreferences';
import { isApiError } from '@/services/api/errors';
import type {
  ExecutionLogLevel,
  TaskStepStatus,
} from '@/types/domain';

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

function logLevelTone(level: ExecutionLogLevel): NonNullable<BadgeProps['tone']> {
  switch (level) {
    case 'ERROR':
      return 'danger';
    case 'WARN':
      return 'warning';
    case 'INFO':
      return 'info';
    case 'DEBUG':
      return 'neutral';
  }
}

function stepOriginTone(origin: 'PLAN' | 'DOCUMENTATION' | 'CORRECTION'): NonNullable<BadgeProps['tone']> {
  switch (origin) {
    case 'CORRECTION':
      return 'warning';
    case 'DOCUMENTATION':
      return 'info';
    case 'PLAN':
      return 'neutral';
  }
}

const EMPTY_LOGS: readonly never[] = [];

/**
 * Detailed execution inspector (/executions/:executionId).
 * Combines authoritative persisted REST logs (`GET /executions/{id}/log`, keyed and ordered by
 * `sequence`) with coalesced SSE `execution.log` pull notifications and manual `?after=` sync.
 * All log text is rendered strictly as untrusted plain text (never HTML).
 */
export function ExecutionDetailPage() {
  const { executionId } = useParams<{ executionId: string }>();
  const { baseUrl, sseState, sseReconnectAttempt, reconnectSse } = useWorkspace();
  const { preferences, setLogAutoScroll, setLogLineWrap, t } = useUiPreferences();
  const executionQuery = useExecutionDetail(executionId);
  const {
    logs: mergedLogs,
    isSyncing: isLoadingNewerLogs,
    syncError,
    syncNewerLogs,
    resetIncrementalLogs,
  } = useSynchronizedExecutionLogs(executionId, executionQuery.data?.data.logs ?? EMPTY_LOGS);

  const [levelFilter, setLevelFilter] = useState<ExecutionLogLevel | 'ALL'>('ALL');
  const [logSearch, setLogSearch] = useState('');
  const logContainerRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!preferences.logAutoScroll) return;
    const container = logContainerRef.current;
    if (container) {
      container.scrollTop = container.scrollHeight;
    }
  }, [mergedLogs.length, preferences.logAutoScroll]);

  if (executionQuery.isPending) {
    return (
      <div>
        <PageHeader title="Execution Details" description="Loading execution steps and logs…" />
        <LoadingState label="Loading execution details…" />
      </div>
    );
  }

  if (executionQuery.isError) {
    return (
      <div className="space-y-4">
        <Link
          to="/executions"
          className="inline-flex items-center gap-1.5 text-[12px] text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)]"
        >
          <ArrowLeft aria-hidden="true" className="h-3.5 w-3.5" />
          Back to Executions
        </Link>
        {isApiError(executionQuery.error) &&
        executionQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={executionQuery.error.message}
            onRetry={() => void executionQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load execution details"
            error={executionQuery.error}
            onRetry={() => void executionQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const execution = executionQuery.data.data;
  const searchTerm = logSearch.trim().toLowerCase();
  const visibleLogs = mergedLogs.filter((entry) => {
    if (levelFilter !== 'ALL' && entry.level !== levelFilter) return false;
    if (!searchTerm) return true;
    return (
      entry.message.toLowerCase().includes(searchTerm) ||
      (entry.source?.toLowerCase().includes(searchTerm) ?? false)
    );
  });

  const canReconnect =
    sseState === 'reconnecting' || sseState === 'disconnected' || sseState === 'unavailable';

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Link
          to="/executions"
          className="inline-flex items-center gap-1.5 text-[12px] text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)]"
        >
          <ArrowLeft aria-hidden="true" className="h-3.5 w-3.5" />
          Back to Executions
        </Link>
        <div className="flex flex-wrap items-center gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
          <span>{execution.id}</span>
          <span>·</span>
          <Link
            to={`/tasks/${execution.taskId}`}
            className="text-[var(--dg-accent)] hover:underline"
          >
            {execution.taskId}
          </Link>
          {execution.projectId && (
            <>
              <span>·</span>
              <Link
                to={`/projects/${execution.projectId}`}
                className="text-[var(--dg-text-secondary)] hover:text-[var(--dg-accent)] hover:underline"
              >
                {execution.projectName}
              </Link>
            </>
          )}
        </div>
      </div>

      <PageHeader
        title={`Execution ${execution.id}`}
        description={execution.taskTitle}
        actions={
          <>
            {execution.number !== undefined && (
              <Badge tone="neutral" mono>
                Run #{execution.number}
              </Badge>
            )}
            {execution.planVersion !== undefined && (
              <Badge tone="neutral" mono>
                Plan v{execution.planVersion}
              </Badge>
            )}
            <ExecutionStatusBadge status={execution.status} />
            {canReconnect && (
              <Button size="sm" variant="secondary" onClick={reconnectSse}>
                <WifiOff aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-warning)]" />
                Reconnect SSE
              </Button>
            )}
            <Button
              size="sm"
              variant="secondary"
              onClick={() => {
                resetIncrementalLogs();
                void executionQuery.refetch();
              }}
              disabled={executionQuery.isFetching}
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${executionQuery.isFetching ? 'animate-spin' : ''}`}
              />
              Refresh
            </Button>
          </>
        }
      />

      {/* Metadata & Outcome */}
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-3">
        <Panel title="Execution Metadata" subtitle="Authoritative run telemetry from Backend">
          <dl className="space-y-2 text-[12px]">
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Identifier</dt>
              <dd className="font-mono text-[var(--dg-text-primary)]">{execution.id}</dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Related task</dt>
              <dd>
                <Link
                  to={`/tasks/${execution.taskId}`}
                  className="font-mono text-[var(--dg-accent)] hover:underline"
                >
                  {execution.taskId}
                </Link>
              </dd>
            </div>
            {execution.planVersion !== undefined && (
              <div className="flex items-center justify-between gap-2">
                <dt className="text-[var(--dg-text-muted)]">Plan version</dt>
                <dd className="font-mono text-[var(--dg-text-primary)]">
                  v{execution.planVersion}
                  {execution.number !== undefined ? ` (run #${execution.number})` : ''}
                </dd>
              </div>
            )}
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Agent</dt>
              <dd>
                <Link to="/agents">
                  <Badge tone="neutral" mono>
                    {execution.agent}
                  </Badge>
                </Link>
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Started</dt>
              <dd className="font-mono tabular-nums text-[var(--dg-text-secondary)]">
                {formatShortTimestamp(execution.startedAt)}
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Finished</dt>
              <dd className="font-mono tabular-nums text-[var(--dg-text-secondary)]">
                {formatShortTimestamp(execution.finishedAt)}
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Duration</dt>
              <dd className="font-mono tabular-nums text-[var(--dg-text-primary)]">
                {formatDurationMs(execution.durationMs)}
              </dd>
            </div>
          </dl>
        </Panel>

        <Panel
          className="xl:col-span-2"
          title="Result & Stream State"
          subtitle="Observed execution outcome and live connection state"
          action={<Radio aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          <div className="space-y-3 text-[13px]">
            <div className="flex flex-wrap items-center gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
              <StatusDot
                tone={
                  sseState === 'connected'
                    ? 'success'
                    : sseState === 'reconnecting' || sseState === 'connecting'
                      ? 'warning'
                      : sseState === 'demo_static'
                        ? 'accent'
                        : 'danger'
                }
                active={sseState === 'reconnecting' || sseState === 'connecting'}
              />
              <span>
                Stream:{' '}
                {sseState === 'reconnecting'
                  ? `reconnecting (#${sseReconnectAttempt})`
                  : sseState === 'demo_static'
                    ? 'static demo snapshot (no simulated streaming)'
                    : sseState}
              </span>
            </div>

            {execution.errorMessage && (
              <div
                role="alert"
                className="flex items-start gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)] p-3 text-[12px]"
              >
                <AlertCircle aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
                <span className="font-mono text-[var(--dg-text-primary)]">
                  {execution.errorMessage}
                </span>
              </div>
            )}

            {execution.result && (
              <div className="flex items-start gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-success-border)] bg-[var(--dg-success-bg)] p-3 text-[12px]">
                <CheckCircle2 aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-success)]" />
                <span className="text-[var(--dg-text-primary)]">{execution.result}</span>
              </div>
            )}

            {!execution.result && !execution.errorMessage && (
              <p className="text-[12px] text-[var(--dg-text-secondary)]">
                {execution.summary ??
                  'Execution is in progress; final result will be populated upon completion.'}
              </p>
            )}
          </div>
        </Panel>
      </div>

      {/* Execution Steps (supports dynamic DOCUMENTATION / CORRECTION origins from B7.3) */}
      <Panel
        title="Steps"
        subtitle={`${execution.steps.length} recorded step(s)`}
        action={<ListChecks aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
      >
        {execution.steps.length === 0 ? (
          <EmptyState
            title="No steps reported"
            description="Step progress records will appear as the Backend executes this run."
          />
        ) : (
          <ol className="divide-y divide-[var(--dg-border-subtle)]">
            {execution.steps.map((step) => (
              <li
                key={step.id}
                className="flex flex-wrap items-start justify-between gap-3 py-2.5 first:pt-0 last:pb-0"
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
                  {step.detail && (
                    <p className="mt-1 whitespace-pre-wrap break-words text-[12px] text-[var(--dg-text-secondary)]">
                      {step.detail}
                    </p>
                  )}
                  {step.files && step.files.length > 0 && (
                    <div className="mt-1.5 flex flex-wrap gap-1">
                      {step.files.map((filePath) => (
                        <span
                          key={filePath}
                          className="rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-1.5 py-0.5 font-mono text-[11px] text-[var(--dg-text-muted)]"
                        >
                          {filePath}
                        </span>
                      ))}
                    </div>
                  )}
                </div>
                <div className="flex shrink-0 items-center gap-2">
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

      {/* Safe Log Viewer */}
      <Panel
        title="Execution Logs"
        subtitle={`${visibleLogs.length} of ${mergedLogs.length} log line(s) · rendered safely as plain text`}
        action={
          <div className="flex flex-wrap items-center gap-1.5">
            <Button
              size="sm"
              variant={preferences.logAutoScroll ? 'primary' : 'ghost'}
              aria-pressed={preferences.logAutoScroll}
              onClick={() => setLogAutoScroll(!preferences.logAutoScroll)}
            >
              <ArrowDownToLine aria-hidden="true" className="h-3 w-3" />
              {t('executions.autoScroll')}
            </Button>
            <Button
              size="sm"
              variant={preferences.logLineWrap ? 'primary' : 'ghost'}
              aria-pressed={preferences.logLineWrap}
              onClick={() => setLogLineWrap(!preferences.logLineWrap)}
            >
              <WrapText aria-hidden="true" className="h-3 w-3" />
              {t('executions.lineWrap')}
            </Button>
            <Button
              size="sm"
              variant="ghost"
              disabled={isLoadingNewerLogs}
              onClick={() => void syncNewerLogs()}
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3 w-3 ${isLoadingNewerLogs ? 'animate-spin' : ''}`}
              />
              Fetch Newer Logs
            </Button>
            <Terminal aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />
          </div>
        }
      >
        {canReconnect && (
          <div className="mb-3">
            <Alert
              tone="warning"
              action={
                <Button size="sm" variant="secondary" onClick={reconnectSse}>
                  {t('common.reconnect')}
                </Button>
              }
            >
              {t('executions.staleWarning')}
            </Alert>
          </div>
        )}

        {Boolean(syncError) && (
          <div className="mb-3">
            <ErrorState
              title="Could not fetch newer log entries — showing previously loaded logs"
              error={syncError}
              onRetry={() => void syncNewerLogs()}
            />
          </div>
        )}

        <div className="mb-3 flex flex-wrap items-center gap-2">
          <div className="min-w-[200px] flex-1">
            <Input
              type="search"
              aria-label="Filter execution logs"
              placeholder="Filter log lines…"
              value={logSearch}
              onChange={(event) => setLogSearch(event.target.value)}
            />
          </div>
          <select
            aria-label="Filter logs by level"
            value={levelFilter}
            onChange={(event) => setLevelFilter(event.target.value as ExecutionLogLevel | 'ALL')}
            className="h-8 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[12px] text-[var(--dg-text-primary)]"
          >
            <option value="ALL">ALL LEVELS</option>
            <option value="DEBUG">DEBUG</option>
            <option value="INFO">INFO</option>
            <option value="WARN">WARN</option>
            <option value="ERROR">ERROR</option>
          </select>
          {visibleLogs.length > 0 && (
            <Button
              size="sm"
              variant="secondary"
              onClick={() => {
                if (logContainerRef.current) {
                  logContainerRef.current.scrollTop = logContainerRef.current.scrollHeight;
                }
              }}
            >
              <ArrowDownToLine aria-hidden="true" className="h-3.5 w-3.5" />
              {t('executions.jumpToBottom')}
            </Button>
          )}
        </div>

        {visibleLogs.length === 0 ? (
          <EmptyState
            title="No log entries"
            description={
              mergedLogs.length === 0
                ? 'No logs have been emitted for this execution yet.'
                : 'No log lines match the active level or text filter.'
            }
          />
        ) : (
          <div
            ref={logContainerRef}
            role="log"
            aria-label="Execution output logs"
            className="max-h-96 overflow-auto rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 font-mono text-[12px]"
          >
            <ol className="space-y-1.5">
              {visibleLogs.map((entry) => (
                <li key={entry.id} className="flex items-start gap-2.5 leading-5">
                  {entry.sequence !== undefined && (
                    <span className="shrink-0 tabular-nums text-[11px] text-[var(--dg-text-muted)]">
                      #{entry.sequence}
                    </span>
                  )}
                  <span className="shrink-0 tabular-nums text-[11px] text-[var(--dg-text-muted)]">
                    {formatShortTimestamp(entry.timestamp)}
                  </span>
                  <Badge tone={logLevelTone(entry.level)} mono className="shrink-0">
                    {entry.level}
                  </Badge>
                  {entry.source && (
                    <span className="shrink-0 text-[11px] text-[var(--dg-text-secondary)]">
                      [{entry.source}]
                    </span>
                  )}
                  <span
                    className={`min-w-0 flex-1 text-[var(--dg-text-primary)] ${
                      preferences.logLineWrap
                        ? 'whitespace-pre-wrap break-words'
                        : 'whitespace-pre'
                    }`}
                  >
                    {entry.message}
                  </span>
                </li>
              ))}
            </ol>
          </div>
        )}
      </Panel>
    </div>
  );
}
