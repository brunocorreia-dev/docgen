import { ArrowRight, Radio, RefreshCw, Search, WifiOff, X } from 'lucide-react';
import { Link, useSearchParams } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  BackendUnavailableState,
  EmptyState,
  ErrorState,
  LoadingState,
} from '@/components/feedback/StateViews';
import { ExecutionStatusBadge } from '@/components/shared/ExecutionStatusBadge';
import { PageHeader } from '@/components/shared/PageHeader';
import { StatusDot, type StatusDotTone } from '@/components/shared/StatusDot';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import { usePaginatedExecutions } from '@/hooks/useExecutions';
import { useProjects } from '@/hooks/useProjects';
import { formatDurationMs, formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import type { SseConnectionState } from '@/services/events/sseClient';
import {
  AGENT_ROLES,
  AgentRoleSchema,
  ExecutionStatusSchema,
  type AgentRole,
  type ExecutionStatus,
} from '@/types/domain';

const EXECUTION_STATUS_OPTIONS: ExecutionStatus[] = [
  'PENDING',
  'RUNNING',
  'COMPLETED',
  'FAILED',
  'CANCELLED',
];

function parseExecutionStatus(raw: string | null): ExecutionStatus | 'ALL' {
  if (!raw) return 'ALL';
  const parsed = ExecutionStatusSchema.safeParse(raw);
  return parsed.success ? parsed.data : 'ALL';
}

function parseAgentRole(raw: string | null): AgentRole | 'ALL' {
  if (!raw) return 'ALL';
  const parsed = AgentRoleSchema.safeParse(raw);
  return parsed.success ? parsed.data : 'ALL';
}

function streamBadgeMeta(
  state: SseConnectionState,
  attempt: number,
): { tone: StatusDotTone; label: string; description: string; canReconnect: boolean } {
  switch (state) {
    case 'connected':
      return {
        tone: 'success',
        label: 'SSE connected',
        description: 'Receiving real-time execution and step events from the local Backend.',
        canReconnect: false,
      };
    case 'connecting':
      return {
        tone: 'warning',
        label: 'SSE connecting',
        description: 'Establishing event stream connection to /api/v1/events.',
        canReconnect: false,
      };
    case 'reconnecting':
      return {
        tone: 'warning',
        label: `SSE reconnecting (attempt #${attempt})`,
        description:
          'Connection lost; automatic exponential backoff is active. REST snapshots remain authoritative.',
        canReconnect: true,
      };
    case 'demo_static':
      return {
        tone: 'accent',
        label: 'SSE static demo',
        description:
          'Demo mode shows static fixture snapshots only. Real-time agent activity is never simulated.',
        canReconnect: false,
      };
    case 'unavailable':
    case 'disconnected':
      return {
        tone: 'danger',
        label: state === 'unavailable' ? 'SSE unavailable' : 'SSE disconnected',
        description:
          'Live event stream is offline. Reconnect when the local Backend server is reachable.',
        canReconnect: true,
      };
    default:
      return {
        tone: 'neutral',
        label: 'SSE idle',
        description: 'Event stream not started.',
        canReconnect: true,
      };
  }
}

/**
 * Operational Executions view (/executions) with URL-synced filters, cursor-paginated task
 * execution history, direct taskId lookup, real SSE diagnostics, and step/log inspection links.
 */
export function ExecutionsPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const { activeProjectId, baseUrl, sseState, sseReconnectAttempt, reconnectSse } = useWorkspace();
  const projectsQuery = useProjects();

  const statusFilter = parseExecutionStatus(searchParams.get('status'));
  const agentFilter = parseAgentRole(searchParams.get('agent'));
  const urlProjectId = searchParams.get('projectId');
  const urlTaskId = searchParams.get('taskId');
  const effectiveProjectId = urlProjectId ?? activeProjectId ?? null;
  const searchQuery = searchParams.get('q') ?? '';

  const executionsQuery = usePaginatedExecutions({
    projectId: effectiveProjectId,
    taskId: urlTaskId,
    status: statusFilter,
    agent: agentFilter,
    query: searchQuery,
  });

  function updateParam(key: string, value: string | null) {
    const next = new URLSearchParams(searchParams);
    if (!value || value === 'ALL') {
      next.delete(key);
    } else {
      next.set(key, value);
    }
    setSearchParams(next, { replace: true });
  }

  function clearFilters() {
    setSearchParams({}, { replace: true });
  }

  const streamMeta = streamBadgeMeta(sseState, sseReconnectAttempt);

  if (executionsQuery.isPending) {
    return (
      <div>
        <PageHeader
          title="Executions"
          description="Monitor active and historical agent runs, step timelines, and streamed logs."
        />
        <LoadingState label="Loading executions…" />
      </div>
    );
  }

  // Only show full-page error when no pages have loaded yet; preserve already-loaded history if a
  // subsequent pagination request fails.
  if (executionsQuery.isError && executionsQuery.loadedPages === 0) {
    return (
      <div>
        <PageHeader
          title="Executions"
          description="Monitor active and historical agent runs, step timelines, and streamed logs."
        />
        {isApiError(executionsQuery.error) &&
        executionsQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={executionsQuery.error.message}
            onRetry={() => void executionsQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load executions"
            error={executionsQuery.error}
            onRetry={() => void executionsQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const executions = executionsQuery.executions;
  const activeExecutions = executions.filter(
    (exec) => exec.status === 'RUNNING' || exec.status === 'PENDING',
  );
  const projects = projectsQuery.data?.data ?? [];
  const hasActiveFilter =
    statusFilter !== 'ALL' ||
    agentFilter !== 'ALL' ||
    Boolean(urlProjectId) ||
    Boolean(urlTaskId) ||
    Boolean(searchQuery.trim());

  return (
    <div className="space-y-5">
      <PageHeader
        title="Executions"
        description="Monitor active and historical agent runs, step timelines, and streamed logs."
        actions={
          <>
            {streamMeta.canReconnect && (
              <Button size="sm" variant="secondary" onClick={reconnectSse}>
                <WifiOff aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-warning)]" />
                Reconnect Stream
              </Button>
            )}
            <Button
              size="sm"
              variant="secondary"
              onClick={() => void executionsQuery.refetch()}
              disabled={executionsQuery.isFetching}
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${executionsQuery.isFetching ? 'animate-spin' : ''}`}
              />
              Refresh
            </Button>
          </>
        }
      />

      {/* Realtime SSE stream status strip */}
      <div
        role="status"
        aria-label="Realtime execution stream status"
        className="flex flex-wrap items-center justify-between gap-3 rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-4 py-2.5 text-[12px]"
      >
        <div className="flex min-w-0 items-center gap-2.5">
          <Radio aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-text-muted)]" />
          <span className="inline-flex items-center gap-1.5 font-mono font-medium text-[var(--dg-text-primary)]">
            <StatusDot
              tone={streamMeta.tone}
              active={sseState === 'connecting' || sseState === 'reconnecting'}
            />
            {streamMeta.label}
          </span>
          <span className="text-[var(--dg-text-secondary)]">{streamMeta.description}</span>
        </div>
        <Badge tone="neutral" mono>
          {activeExecutions.length} active · {executions.length} shown
        </Badge>
      </div>

      {/* Filter toolbar */}
      <div className="flex flex-wrap items-end gap-3 rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-3">
        <div className="min-w-[200px] flex-1">
          <label
            htmlFor="execution-search-input"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Search
          </label>
          <div className="relative">
            <Search
              aria-hidden="true"
              className="pointer-events-none absolute left-2.5 top-2 h-4 w-4 text-[var(--dg-text-muted)]"
            />
            <Input
              id="execution-search-input"
              type="search"
              placeholder="Execution ID, task ID, title, or agent…"
              value={searchQuery}
              onChange={(event) => updateParam('q', event.target.value || null)}
              className="pl-8"
            />
          </div>
        </div>

        <div className="w-full sm:w-44">
          <label
            htmlFor="execution-status-filter"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            State
          </label>
          <select
            id="execution-status-filter"
            aria-label="Filter by execution state"
            value={statusFilter}
            onChange={(event) => updateParam('status', event.target.value)}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[12px] text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)]"
          >
            <option value="ALL">ALL STATES</option>
            {EXECUTION_STATUS_OPTIONS.map((status) => (
              <option key={status} value={status}>
                {status}
              </option>
            ))}
          </select>
        </div>

        <div className="w-full sm:w-44">
          <label
            htmlFor="execution-agent-filter"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Agent
          </label>
          <select
            id="execution-agent-filter"
            aria-label="Filter by agent"
            value={agentFilter}
            onChange={(event) => updateParam('agent', event.target.value)}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 text-[12px] text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)]"
          >
            <option value="ALL">All agents (7)</option>
            {AGENT_ROLES.map((role) => (
              <option key={role} value={role}>
                {role}
              </option>
            ))}
          </select>
        </div>

        <div className="w-full sm:w-48">
          <label
            htmlFor="execution-project-filter"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Project Scope
          </label>
          <select
            id="execution-project-filter"
            aria-label="Filter executions by project"
            value={effectiveProjectId ?? ''}
            onChange={(event) => updateParam('projectId', event.target.value || null)}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 text-[12px] text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)]"
          >
            <option value="">All workspace projects</option>
            {projects.map((project) => (
              <option key={project.id} value={project.id}>
                {project.name}
              </option>
            ))}
          </select>
        </div>

        {hasActiveFilter && (
          <Button size="md" variant="ghost" onClick={clearFilters}>
            <X aria-hidden="true" className="h-3.5 w-3.5" />
            Reset
          </Button>
        )}
      </div>

      {urlTaskId && (
        <div
          role="status"
          className="flex flex-wrap items-center justify-between gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-3 py-2 text-[12px]"
        >
          <span className="text-[var(--dg-text-secondary)]">
            Scoped directly to task{' '}
            <Link
              to={`/tasks/${encodeURIComponent(urlTaskId)}`}
              className="font-mono text-[var(--dg-accent)] hover:underline"
            >
              {urlTaskId}
            </Link>
          </span>
          <Button size="sm" variant="ghost" onClick={() => updateParam('taskId', null)}>
            Clear task filter
          </Button>
        </div>
      )}

      {/* Explicit error feedback if loading an additional pagination page fails (preserving already-loaded history) */}
      {executionsQuery.isFetchNextPageError && executionsQuery.error && (
        <ErrorState
          title="Could not load additional execution history"
          error={executionsQuery.error}
          onRetry={() => void executionsQuery.fetchNextPage()}
        />
      )}

      {/* Explicit partial-history indicator so page 1 is never misrepresented as complete history */}
      {!urlTaskId && executionsQuery.hasNextPage && (
        <div
          role="status"
          className="flex flex-wrap items-center justify-between gap-3 rounded-[var(--dg-radius-md)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/30 px-3.5 py-2.5 text-[12px]"
        >
          <span className="text-[var(--dg-text-primary)]">
            Showing partial history ({executionsQuery.scannedTasks} task(s) scanned across{' '}
            {executionsQuery.loadedPages} page(s)) — older tasks may have additional executions.
          </span>
          <Button
            size="sm"
            variant="secondary"
            disabled={executionsQuery.isFetchingNextPage}
            onClick={() => void executionsQuery.fetchNextPage()}
          >
            {executionsQuery.isFetchingNextPage ? 'Loading more…' : 'Load More History'}
          </Button>
        </div>
      )}

      {/* Executions Table */}
      {executions.length === 0 ? (
        <EmptyState
          title="No executions found"
          description={
            executionsQuery.hasNextPage
              ? `No executions matched in the first ${executionsQuery.scannedTasks} task(s) scanned. Older tasks may still have matching executions.`
              : hasActiveFilter
                ? 'No executions match the active filters. Reset filters to see all recorded runs.'
                : 'No executions have been recorded yet. When an agent runs a task via CLI or after plan approval, its execution appears here.'
          }
          action={
            <div className="flex flex-wrap items-center justify-center gap-2">
              {executionsQuery.hasNextPage && (
                <Button
                  size="sm"
                  variant="primary"
                  disabled={executionsQuery.isFetchingNextPage}
                  onClick={() => void executionsQuery.fetchNextPage()}
                >
                  {executionsQuery.isFetchingNextPage ? 'Loading more…' : 'Load More History'}
                </Button>
              )}
              {hasActiveFilter && (
                <Button size="sm" variant="secondary" onClick={clearFilters}>
                  Reset filters
                </Button>
              )}
            </div>
          }
        />
      ) : (
        <Panel
          title="Execution History & Active Runs"
          subtitle={
            executionsQuery.hasNextPage
              ? `${executions.length} execution(s) from ${executionsQuery.scannedTasks} scanned task(s) — more history available`
              : `${executions.length} execution(s) shown · click any execution to inspect steps and logs`
          }
        >
          <div className="overflow-x-auto">
            <table className="w-full border-collapse text-left text-[12px]">
              <thead>
                <tr className="border-b border-[var(--dg-border-subtle)] text-[11px] uppercase tracking-wider text-[var(--dg-text-muted)]">
                  <th className="py-2 pr-3 font-medium">ID</th>
                  <th className="py-2 pr-3 font-medium">Related Task</th>
                  <th className="py-2 pr-3 font-medium">Agent</th>
                  <th className="py-2 pr-3 font-medium">State</th>
                  <th className="py-2 pr-3 font-medium">Started</th>
                  <th className="py-2 pr-3 font-medium">Duration</th>
                  <th className="py-2 pr-3 font-medium">Summary / Result</th>
                  <th className="py-2 text-right font-medium">Inspect</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--dg-border-subtle)]">
                {executions.map((execution) => (
                  <tr key={execution.id} className="hover:bg-[var(--dg-bg-subtle)]/50">
                    <td className="py-3 pr-3 align-top font-mono text-[var(--dg-text-primary)]">
                      <Link
                        to={`/executions/${execution.id}`}
                        className="hover:text-[var(--dg-accent)] hover:underline"
                      >
                        {execution.id}
                      </Link>
                      {(execution.number !== undefined || execution.planVersion !== undefined) && (
                        <div className="mt-1 flex flex-wrap gap-1">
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
                        </div>
                      )}
                    </td>
                    <td className="py-3 pr-3 align-top">
                      <Link
                        to={`/tasks/${execution.taskId}`}
                        className="font-mono text-[11px] text-[var(--dg-accent)] hover:underline"
                      >
                        {execution.taskId}
                      </Link>
                      <div className="mt-0.5 max-w-xs truncate text-[var(--dg-text-primary)]">
                        {execution.taskTitle}
                      </div>
                    </td>
                    <td className="py-3 pr-3 align-top">
                      <Badge tone="neutral" mono>
                        {execution.agent}
                      </Badge>
                    </td>
                    <td className="py-3 pr-3 align-top">
                      <ExecutionStatusBadge status={execution.status} />
                    </td>
                    <td className="py-3 pr-3 align-top font-mono tabular-nums text-[var(--dg-text-muted)]">
                      {formatShortTimestamp(execution.startedAt)}
                    </td>
                    <td className="py-3 pr-3 align-top font-mono tabular-nums text-[var(--dg-text-secondary)]">
                      {formatDurationMs(execution.durationMs)}
                    </td>
                    <td className="py-3 pr-3 align-top text-[var(--dg-text-secondary)]">
                      <span className="line-clamp-2 max-w-sm">
                        {execution.summary ?? '—'}
                      </span>
                    </td>
                    <td className="py-3 align-top text-right">
                      <Link
                        to={`/executions/${execution.id}`}
                        className="inline-flex h-7 items-center gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)] hover:bg-[var(--dg-bg-subtle)]"
                      >
                        Logs
                        <ArrowRight aria-hidden="true" className="h-3 w-3" />
                      </Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {executionsQuery.hasNextPage && (
            <div className="mt-4 flex items-center justify-between border-t border-[var(--dg-border-subtle)] pt-3 text-[12px]">
              <span className="text-[var(--dg-text-muted)]">
                Loaded {executionsQuery.scannedTasks} task(s) across {executionsQuery.loadedPages}{' '}
                page(s).
              </span>
              <Button
                size="sm"
                variant="secondary"
                disabled={executionsQuery.isFetchingNextPage}
                onClick={() => void executionsQuery.fetchNextPage()}
              >
                {executionsQuery.isFetchingNextPage ? 'Loading more…' : 'Load More History'}
              </Button>
            </div>
          )}
        </Panel>
      )}
    </div>
  );
}
