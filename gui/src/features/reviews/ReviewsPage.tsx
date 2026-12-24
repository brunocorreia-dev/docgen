import { ArrowRight, RefreshCw, Search, ShieldCheck, X } from 'lucide-react';
import { Link, useSearchParams } from 'react-router-dom';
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
import { useRequestTaskReview, useTaskReviews } from '@/hooks/useReviews';
import { useTasks } from '@/hooks/useTasks';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import {
  buildTaskReviewKey,
  type ReviewStateOrVerdictFilter,
  type TaskReview,
} from '@/types/domain';
import { ReviewStatusBadge } from './ReviewComponents';

const FILTER_OPTIONS: ReviewStateOrVerdictFilter[] = [
  'ALL',
  'APPROVED',
  'CHANGES_REQUESTED',
  'RUNNING',
  'FAILED',
];

function parseFilter(raw: string | null): ReviewStateOrVerdictFilter {
  if (raw && (FILTER_OPTIONS as readonly string[]).includes(raw)) {
    return raw as ReviewStateOrVerdictFilter;
  }
  return 'ALL';
}

function matchesReviewFilter(review: TaskReview, filter: ReviewStateOrVerdictFilter): boolean {
  if (filter === 'ALL') return true;
  if (filter === 'RUNNING') return review.state === 'RUNNING';
  if (filter === 'FAILED') return review.state === 'FAILED';
  return review.state === 'DONE' && review.verdict === filter;
}

/**
 * Task-scoped Reviews directory (/reviews), aligned strictly to OpenAPI 0.7.0-draft:
 * because the contract exposes `GET /api/v1/tasks/{taskId}/reviews` (no global `/reviews`
 * endpoint), users browse tasks and inspect or request reviews per task with composite
 * `(taskId, number)` identity so review numbers never collide across tasks.
 */
export function ReviewsPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const { activeProjectId, baseUrl } = useWorkspace();
  const projectsQuery = useProjects();

  const statusFilter = parseFilter(searchParams.get('verdict'));
  const urlProjectId = searchParams.get('projectId');
  const effectiveProjectId = urlProjectId ?? activeProjectId ?? null;
  const searchQuery = searchParams.get('q') ?? '';
  const urlTaskId = searchParams.get('taskId');

  const tasksQuery = useTasks({
    projectId: effectiveProjectId,
    query: searchQuery,
  });

  const tasks = tasksQuery.data?.data ?? [];
  const selectedTask =
    (urlTaskId ? tasks.find((task) => task.id === urlTaskId) : null) ?? tasks[0] ?? null;
  const selectedTaskId = selectedTask?.id ?? urlTaskId ?? undefined;

  const reviewsQuery = useTaskReviews(selectedTaskId);
  const requestReviewMutation = useRequestTaskReview(selectedTaskId ?? '');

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
          title="Reviews"
          description="Task-scoped technical reviews, Backend-computed verdicts, and deterministic vs model findings."
        />
        <LoadingState label="Loading tasks for reviews…" />
      </div>
    );
  }

  if (tasksQuery.isError) {
    return (
      <div>
        <PageHeader
          title="Reviews"
          description="Task-scoped technical reviews, Backend-computed verdicts, and deterministic vs model findings."
        />
        {isApiError(tasksQuery.error) && tasksQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={tasksQuery.error.message}
            onRetry={() => void tasksQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load tasks for reviews"
            error={tasksQuery.error}
            onRetry={() => void tasksQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const projects = projectsQuery.data?.data ?? [];
  const allTaskReviews = reviewsQuery.data?.data ?? [];
  const filteredReviews = allTaskReviews.filter((review) =>
    matchesReviewFilter(review, statusFilter),
  );
  const latestReviewNumber =
    allTaskReviews.length > 0 ? allTaskReviews[allTaskReviews.length - 1]!.number : null;
  const hasRunningReview = allTaskReviews.some((review) => review.state === 'RUNNING');
  const isSelectedTaskFinished =
    selectedTask !== null &&
    (selectedTask.status === 'COMPLETED' ||
      selectedTask.status === 'FAILED' ||
      selectedTask.status === 'CANCELLED');
  const canRequestNewReview = Boolean(selectedTaskId) && isSelectedTaskFinished && !hasRunningReview;

  const hasActiveFilter =
    statusFilter !== 'ALL' || Boolean(urlProjectId) || Boolean(searchQuery.trim());

  return (
    <div className="space-y-5">
      <PageHeader
        title="Reviews"
        description="Task-scoped technical reviews, Backend-computed verdicts, and deterministic vs model findings."
        actions={
          <Button
            size="sm"
            variant="secondary"
            onClick={() => {
              void tasksQuery.refetch();
              if (selectedTaskId) {
                void reviewsQuery.refetch();
              }
            }}
            disabled={tasksQuery.isFetching || reviewsQuery.isFetching}
          >
            <RefreshCw
              aria-hidden="true"
              className={`h-3.5 w-3.5 ${tasksQuery.isFetching || reviewsQuery.isFetching ? 'animate-spin' : ''}`}
            />
            Refresh
          </Button>
        }
      />

      {/* Filter toolbar */}
      <div className="flex flex-wrap items-end gap-3 rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-3">
        <div className="min-w-[200px] flex-1">
          <label
            htmlFor="review-search-input"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Filter Tasks
          </label>
          <div className="relative">
            <Search
              aria-hidden="true"
              className="pointer-events-none absolute left-2.5 top-2 h-4 w-4 text-[var(--dg-text-muted)]"
            />
            <Input
              id="review-search-input"
              type="search"
              placeholder="Task ID, title, or project…"
              value={searchQuery}
              onChange={(event) => updateParam('q', event.target.value || null)}
              className="pl-8"
            />
          </div>
        </div>

        <div className="w-full sm:w-52">
          <label
            htmlFor="review-verdict-filter"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Outcome / State
          </label>
          <select
            id="review-verdict-filter"
            aria-label="Filter by review verdict"
            value={statusFilter}
            onChange={(event) => updateParam('verdict', event.target.value)}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[12px] text-[var(--dg-text-primary)]"
          >
            <option value="ALL">ALL OUTCOMES</option>
            <option value="APPROVED">APPROVED</option>
            <option value="CHANGES_REQUESTED">CHANGES_REQUESTED</option>
            <option value="RUNNING">RUNNING</option>
            <option value="FAILED">FAILED</option>
          </select>
        </div>

        <div className="w-full sm:w-52">
          <label
            htmlFor="review-project-filter"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Project Scope
          </label>
          <select
            id="review-project-filter"
            aria-label="Filter reviews by project"
            value={effectiveProjectId ?? ''}
            onChange={(event) => updateParam('projectId', event.target.value || null)}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 text-[12px] text-[var(--dg-text-primary)]"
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

      {tasks.length === 0 ? (
        <EmptyState
          title="No tasks available"
          description={
            hasActiveFilter
              ? 'No tasks match the active filters.'
              : 'Create and execute a task to inspect its technical reviews here.'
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
        <div className="grid grid-cols-1 gap-4 xl:grid-cols-12">
          {/* Task selector list */}
          <Panel
            className="xl:col-span-4"
            title="Tasks"
            subtitle="Select a task to load GET /api/v1/tasks/{taskId}/reviews"
          >
            <ul className="space-y-1.5" aria-label="Tasks with reviews">
              {tasks.map((task) => {
                const isSelected = task.id === selectedTaskId;
                return (
                  <li key={task.id}>
                    <button
                      type="button"
                      onClick={() => {
                        requestReviewMutation.reset();
                        updateParam('taskId', task.id);
                      }}
                      aria-current={isSelected ? 'true' : undefined}
                      className={`w-full rounded-[var(--dg-radius-md)] border px-3 py-2.5 text-left transition-colors ${
                        isSelected
                          ? 'border-[var(--dg-accent)] bg-[var(--dg-bg-subtle)]'
                          : 'border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] hover:bg-[var(--dg-bg-subtle)]/50'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="truncate font-mono text-[11px] font-semibold text-[var(--dg-text-primary)]">
                          {task.id}
                        </span>
                        <TaskStateBadge status={task.status} />
                      </div>
                      <p className="mt-1 line-clamp-2 text-[12px] text-[var(--dg-text-secondary)]">
                        {task.title}
                      </p>
                      <p className="mt-1 font-mono text-[10px] text-[var(--dg-text-muted)]">
                        {task.projectName}
                      </p>
                    </button>
                  </li>
                );
              })}
            </ul>
          </Panel>

          {/* Task-scoped reviews panel */}
          <div className="space-y-4 xl:col-span-8">
            <Panel
              title={
                selectedTask
                  ? `Reviews for ${selectedTask.id}`
                  : selectedTaskId
                    ? `Reviews for ${selectedTaskId}`
                    : 'Task Reviews'
              }
              subtitle={
                selectedTask
                  ? selectedTask.title
                  : 'Select a task on the left to inspect its reviews'
              }
              action={
                <div className="flex flex-wrap items-center gap-2">
                  {selectedTaskId && (
                    <Link
                      to={`/tasks/${encodeURIComponent(selectedTaskId)}`}
                      className="font-mono text-[11px] text-[var(--dg-accent)] hover:underline"
                    >
                      Open Task
                    </Link>
                  )}
                  {canRequestNewReview && (
                    <Button
                      size="sm"
                      variant="primary"
                      disabled={requestReviewMutation.isPending}
                      onClick={() => {
                        requestReviewMutation.reset();
                        requestReviewMutation.mutate();
                      }}
                    >
                      <ShieldCheck aria-hidden="true" className="h-3.5 w-3.5" />
                      Request New Review
                    </Button>
                  )}
                </div>
              }
            >
              <div className="space-y-4">
                {requestReviewMutation.isError && (
                  <ErrorState
                    title="Could not request new review"
                    error={requestReviewMutation.error}
                  />
                )}

                {reviewsQuery.isPending ? (
                  <LoadingState label="Loading task reviews…" />
                ) : reviewsQuery.isError ? (
                  isApiError(reviewsQuery.error) &&
                  reviewsQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
                    <BackendUnavailableState
                      baseUrl={baseUrl}
                      message={reviewsQuery.error.message}
                      onRetry={() => void reviewsQuery.refetch()}
                    />
                  ) : isApiError(reviewsQuery.error) &&
                    (reviewsQuery.error.kind === 'NOT_FOUND' ||
                      reviewsQuery.error.status === 405) ? (
                    <EmptyState
                      title="Reviews require Backend API 0.7.0-draft (phase B7.3)"
                      description="The connected server returned 404 for GET /api/v1/tasks/{taskId}/reviews (either the task no longer exists or the server implements an earlier contract such as 0.6.0-draft)."
                    />
                  ) : (
                    <ErrorState
                      title="Could not load reviews for this task"
                      error={reviewsQuery.error}
                      onRetry={() => void reviewsQuery.refetch()}
                    />
                  )
                ) : allTaskReviews.length === 0 ? (
                  <EmptyState
                    title="No reviews recorded for this task"
                    description={
                      isSelectedTaskFinished
                        ? 'This task has no recorded reviews (either it did not reach review or changed no files). Use "Request New Review" if it modified files.'
                        : 'Reviews are created automatically after an execution changes repository files.'
                    }
                  />
                ) : filteredReviews.length === 0 ? (
                  <EmptyState
                    title="No reviews match this outcome filter"
                    description="Switch the outcome filter back to ALL OUTCOMES to see every review for this task."
                    action={
                      <Button
                        size="sm"
                        variant="secondary"
                        onClick={() => updateParam('verdict', null)}
                      >
                        Show all outcomes
                      </Button>
                    }
                  />
                ) : (
                  <ul className="space-y-3" aria-label="Selected task reviews">
                    {[...filteredReviews].reverse().map((review) => {
                      const highCount = review.findings.filter((f) => f.severity === 'HIGH').length;
                      const mediumCount = review.findings.filter(
                        (f) => f.severity === 'MEDIUM',
                      ).length;
                      const lowCount = review.findings.filter((f) => f.severity === 'LOW').length;
                      const docgenCount = review.findings.filter(
                        (f) => f.source === 'DOCGEN',
                      ).length;
                      const modelCount = review.findings.filter((f) => f.source === 'MODEL').length;
                      const isLatest = review.number === latestReviewNumber;

                      return (
                        <li
                          key={buildTaskReviewKey(review.taskId, review.number)}
                          className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-4"
                        >
                          <div className="flex flex-wrap items-start justify-between gap-3">
                            <div className="min-w-0 flex-1 space-y-1.5">
                              <div className="flex flex-wrap items-center gap-2">
                                <Link
                                  to={`/tasks/${encodeURIComponent(review.taskId)}/reviews/${review.number}`}
                                  className="font-mono text-[13px] font-semibold text-[var(--dg-accent)] hover:underline"
                                >
                                  {review.taskId} · Review #{review.number}
                                </Link>
                                {isLatest && (
                                  <Badge tone="info" mono>
                                    LATEST
                                  </Badge>
                                )}
                                {review.requested && (
                                  <Badge tone="neutral" mono>
                                    REQUESTED
                                  </Badge>
                                )}
                                <ReviewStatusBadge review={review} />
                              </div>

                              {review.state === 'FAILED' ? (
                                <p className="text-[12px] text-[var(--dg-danger)]">
                                  Not reviewed — {review.failure?.code ?? 'FAILED'}:{' '}
                                  {review.failure?.message ?? 'Review could not complete.'}
                                </p>
                              ) : review.state === 'RUNNING' ? (
                                <p className="text-[12px] text-[var(--dg-text-secondary)]">
                                  Review in progress with model{' '}
                                  <span className="font-mono">{review.model}</span>…
                                </p>
                              ) : (
                                <p className="whitespace-pre-wrap break-words text-[12px] text-[var(--dg-text-secondary)]">
                                  {review.summary ?? 'No summary provided.'}
                                </p>
                              )}
                            </div>

                            <div className="flex shrink-0 flex-col items-end gap-1.5">
                              <span className="font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
                                {formatShortTimestamp(review.finishedAt ?? review.startedAt)}
                              </span>
                              <Link
                                to={`/tasks/${encodeURIComponent(review.taskId)}/reviews/${review.number}`}
                                className="inline-flex items-center gap-1 font-mono text-[11px] text-[var(--dg-accent)] hover:underline"
                              >
                                Inspect Report
                                <ArrowRight aria-hidden="true" className="h-3 w-3" />
                              </Link>
                            </div>
                          </div>

                          <div className="mt-3 flex flex-wrap items-center gap-2 border-t border-[var(--dg-border-subtle)] pt-2.5">
                            <Badge tone="neutral" mono>
                              model: {review.model}
                            </Badge>
                            <Badge tone={highCount > 0 ? 'danger' : 'neutral'} mono>
                              HIGH: {highCount}
                            </Badge>
                            <Badge tone={mediumCount > 0 ? 'warning' : 'neutral'} mono>
                              MEDIUM: {mediumCount}
                            </Badge>
                            <Badge tone="neutral" mono>
                              LOW: {lowCount}
                            </Badge>
                            <Badge tone="info" mono>
                              DOCGEN: {docgenCount}
                            </Badge>
                            <Badge tone="neutral" mono>
                              MODEL: {modelCount}
                            </Badge>
                          </div>
                        </li>
                      );
                    })}
                  </ul>
                )}
              </div>
            </Panel>
          </div>
        </div>
      )}
    </div>
  );
}
