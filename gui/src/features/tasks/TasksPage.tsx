import { ArrowRight, Clock, Plus, RefreshCw, Search, X } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  BackendUnavailableState,
  EmptyState,
  ErrorState,
  LoadingState,
} from '@/components/feedback/StateViews';
import { PageHeader } from '@/components/shared/PageHeader';
import { TaskStateBadge } from '@/components/shared/TaskStateBadge';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import { useProjects } from '@/hooks/useProjects';
import { useTasks } from '@/hooks/useTasks';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import { TASK_STATUSES, TaskStatusSchema, type TaskStatus } from '@/types/domain';
import { CreateTaskDialog } from './CreateTaskDialog';

function parseStatusParam(raw: string | null): TaskStatus | 'ALL' {
  if (!raw) return 'ALL';
  const parsed = TaskStatusSchema.safeParse(raw);
  return parsed.success ? parsed.data : 'ALL';
}

/**
 * Operational task list synchronized with URL query parameters (?status=, ?projectId=, ?q=).
 * Displays and filters exclusively across the 11 official Backend lifecycle states and supports
 * creating tasks via POST /api/v1/tasks (OpenAPI 0.5.0-draft B7.1).
 */
export function TasksPage() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const { activeProjectId, baseUrl } = useWorkspace();
  const projectsQuery = useProjects();
  const [createOpen, setCreateOpen] = useState(false);

  const statusFilter = parseStatusParam(searchParams.get('status'));
  const urlProjectId = searchParams.get('projectId');
  // Explicit URL filter takes precedence; otherwise fall back to the workspace's active project.
  const effectiveProjectId = urlProjectId ?? activeProjectId ?? null;
  const searchQuery = searchParams.get('q') ?? '';

  const tasksQuery = useTasks({
    projectId: effectiveProjectId,
    status: statusFilter,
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

  if (tasksQuery.isPending) {
    return (
      <div>
        <PageHeader
          title="Tasks"
          description="Track task planning, human approvals, execution, and review states."
        />
        <LoadingState label="Loading tasks…" />
      </div>
    );
  }

  if (tasksQuery.isError) {
    return (
      <div>
        <PageHeader
          title="Tasks"
          description="Track task planning, human approvals, execution, and review states."
        />
        {isApiError(tasksQuery.error) &&
        tasksQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={tasksQuery.error.message}
            onRetry={() => void tasksQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load tasks"
            error={tasksQuery.error}
            onRetry={() => void tasksQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const tasks = tasksQuery.data.data;
  const projects = projectsQuery.data?.data ?? [];
  const waitingApprovalCount = tasks.filter(
    (task) => task.status === 'WAITING_APPROVAL',
  ).length;
  const hasActiveFilter =
    statusFilter !== 'ALL' || Boolean(urlProjectId) || Boolean(searchQuery.trim());

  return (
    <div className="space-y-5">
      <PageHeader
        title="Tasks"
        description="Track task planning, human approvals, execution, and review states reported by the Backend."
        actions={
          <>
            {waitingApprovalCount > 0 && statusFilter !== 'WAITING_APPROVAL' && (
              <Button
                size="sm"
                variant="secondary"
                onClick={() => updateParam('status', 'WAITING_APPROVAL')}
              >
                <Clock aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-warning)]" />
                {waitingApprovalCount} Waiting Approval
              </Button>
            )}
            <Button size="sm" variant="primary" onClick={() => setCreateOpen(true)}>
              <Plus aria-hidden="true" className="h-3.5 w-3.5" />
              New Task
            </Button>
            <Button
              size="sm"
              variant="secondary"
              onClick={() => void tasksQuery.refetch()}
              disabled={tasksQuery.isFetching}
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${tasksQuery.isFetching ? 'animate-spin' : ''}`}
              />
              Refresh
            </Button>
          </>
        }
      />

      {/* Filter toolbar */}
      <div className="flex flex-wrap items-end gap-3 rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-3">
        <div className="min-w-[220px] flex-1">
          <label
            htmlFor="task-search-input"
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
              id="task-search-input"
              type="search"
              placeholder="ID, title, or project…"
              value={searchQuery}
              onChange={(event) => updateParam('q', event.target.value || null)}
              className="pl-8"
            />
          </div>
        </div>

        <div className="w-full sm:w-52">
          <label
            htmlFor="task-status-filter"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Backend State
          </label>
          <select
            id="task-status-filter"
            aria-label="Filter by task state"
            value={statusFilter}
            onChange={(event) => updateParam('status', event.target.value)}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[12px] text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)]"
          >
            <option value="ALL">ALL STATES (11)</option>
            {TASK_STATUSES.map((status) => (
              <option key={status} value={status}>
                {status}
              </option>
            ))}
          </select>
        </div>

        <div className="w-full sm:w-52">
          <label
            htmlFor="task-project-filter"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Project Scope
          </label>
          <select
            id="task-project-filter"
            aria-label="Filter by project"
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

      {/* Quick operational filter chips */}
      <div className="flex flex-wrap items-center gap-1.5">
        <Button
          size="sm"
          variant={statusFilter === 'WAITING_APPROVAL' ? 'primary' : 'secondary'}
          onClick={() =>
            updateParam('status', statusFilter === 'WAITING_APPROVAL' ? 'ALL' : 'WAITING_APPROVAL')
          }
        >
          Needs approval
        </Button>
        <Button
          size="sm"
          variant={statusFilter === 'FAILED' ? 'primary' : 'secondary'}
          onClick={() => updateParam('status', statusFilter === 'FAILED' ? 'ALL' : 'FAILED')}
        >
          Failed / Interrupted
        </Button>
      </div>

      {/* Results table */}
      {tasks.length === 0 ? (
        <EmptyState
          title="No tasks match the current filters"
          description={
            hasActiveFilter
              ? 'Adjust or reset the active state, project, or search filters to view other tasks.'
              : 'No tasks are registered yet. Create a task via the DocGen CLI and it will appear here automatically.'
          }
          action={
            hasActiveFilter ? (
              <Button size="sm" variant="secondary" onClick={clearFilters}>
                Reset filters
              </Button>
            ) : undefined
          }
        />
      ) : (
        <Panel
          title="Task Queue"
          subtitle={`${tasks.length} task(s) matching current filter`}
          action={
            statusFilter !== 'ALL' ? (
              <Badge tone="accent" mono>
                state: {statusFilter}
              </Badge>
            ) : undefined
          }
        >
          <div className="overflow-x-auto">
            <table className="w-full border-collapse text-left text-[12px]">
              <thead>
                <tr className="border-b border-[var(--dg-border-subtle)] text-[11px] uppercase tracking-wider text-[var(--dg-text-muted)]">
                  <th className="py-2 pr-3 font-medium">ID</th>
                  <th className="py-2 pr-3 font-medium">Title &amp; Project</th>
                  <th className="py-2 pr-3 font-medium">State</th>
                  <th className="py-2 pr-3 font-medium">Active Agent</th>
                  <th className="py-2 pr-3 font-medium">Updated</th>
                  <th className="py-2 text-right font-medium">Inspect</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--dg-border-subtle)]">
                {tasks.map((task) => (
                  <tr key={task.id} className="hover:bg-[var(--dg-bg-subtle)]/50">
                    <td className="py-3 pr-3 font-mono text-[var(--dg-text-secondary)]">
                      <Link
                        to={`/tasks/${task.id}`}
                        className="hover:text-[var(--dg-accent)] hover:underline"
                      >
                        {task.id}
                      </Link>
                    </td>
                    <td className="py-3 pr-3">
                      <Link
                        to={`/tasks/${task.id}`}
                        className="font-medium text-[var(--dg-text-primary)] hover:text-[var(--dg-accent)] hover:underline"
                      >
                        {task.title}
                      </Link>
                      <div className="mt-0.5 font-mono text-[11px] text-[var(--dg-text-muted)]">
                        <Link
                          to={`/projects/${task.projectId}`}
                          className="hover:text-[var(--dg-text-secondary)] hover:underline"
                        >
                          {task.projectName}
                        </Link>
                      </div>
                    </td>
                    <td className="py-3 pr-3">
                      <TaskStateBadge status={task.status} />
                    </td>
                    <td className="py-3 pr-3 font-mono text-[var(--dg-text-secondary)]">
                      {task.activeAgent ?? '—'}
                    </td>
                    <td className="py-3 pr-3 font-mono tabular-nums text-[var(--dg-text-muted)]">
                      {formatShortTimestamp(task.updatedAt)}
                    </td>
                    <td className="py-3 text-right">
                      <Link
                        to={`/tasks/${task.id}`}
                        className="inline-flex h-7 items-center gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)] hover:bg-[var(--dg-bg-subtle)]"
                      >
                        Details
                        <ArrowRight aria-hidden="true" className="h-3 w-3" />
                      </Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Panel>
      )}

      <CreateTaskDialog
        open={createOpen}
        onOpenChange={setCreateOpen}
        projects={projects}
        defaultProjectId={effectiveProjectId}
        onCreated={(taskId) => navigate(`/tasks/${taskId}`)}
      />
    </div>
  );
}
