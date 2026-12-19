import {
  AlertCircle,
  AlertTriangle,
  ArrowRight,
  CheckCircle2,
  Info,
  RefreshCw,
  Search,
  ShieldAlert,
  ShieldCheck,
  X,
  XCircle,
} from 'lucide-react';
import { Link, useSearchParams } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  BackendUnavailableState,
  EmptyState,
  ErrorState,
  LoadingState,
} from '@/components/feedback/StateViews';
import { PageHeader } from '@/components/shared/PageHeader';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import { useProjects } from '@/hooks/useProjects';
import { useReviews } from '@/hooks/useReviews';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import { ReviewVerdictSchema, type ReviewVerdict } from '@/types/domain';

const VERDICT_OPTIONS: ReviewVerdict[] = ['APPROVED', 'CHANGES_REQUESTED', 'FAILED'];

function parseVerdict(raw: string | null): ReviewVerdict | 'ALL' {
  if (!raw) return 'ALL';
  const parsed = ReviewVerdictSchema.safeParse(raw);
  return parsed.success ? parsed.data : 'ALL';
}

export function VerdictBadge({ verdict }: { verdict: ReviewVerdict }) {
  const meta: Record<
    ReviewVerdict,
    { tone: NonNullable<BadgeProps['tone']>; icon: typeof CheckCircle2 }
  > = {
    APPROVED: { tone: 'success', icon: ShieldCheck },
    CHANGES_REQUESTED: { tone: 'warning', icon: ShieldAlert },
    FAILED: { tone: 'danger', icon: XCircle },
  };
  const { tone, icon: Icon } = meta[verdict];
  return (
    <Badge tone={tone} mono>
      <Icon aria-hidden="true" className="h-3 w-3 shrink-0" />
      {verdict}
    </Badge>
  );
}

/**
 * Operational Reviews directory (/reviews) with severity breakdown badges
 * distinguishing critical findings, warnings, and observations at a glance.
 */
export function ReviewsPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const { activeProjectId, baseUrl } = useWorkspace();
  const projectsQuery = useProjects();

  const verdictFilter = parseVerdict(searchParams.get('verdict'));
  const urlProjectId = searchParams.get('projectId');
  const effectiveProjectId = urlProjectId ?? activeProjectId ?? null;
  const searchQuery = searchParams.get('q') ?? '';

  const reviewsQuery = useReviews({
    projectId: effectiveProjectId,
    verdict: verdictFilter,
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

  if (reviewsQuery.isPending) {
    return (
      <div>
        <PageHeader
          title="Reviews"
          description="Technical review outcomes, evaluated criteria, severity-ranked findings, and recommendations."
        />
        <LoadingState label="Loading reviews…" />
      </div>
    );
  }

  if (reviewsQuery.isError) {
    return (
      <div>
        <PageHeader
          title="Reviews"
          description="Technical review outcomes, evaluated criteria, severity-ranked findings, and recommendations."
        />
        {isApiError(reviewsQuery.error) &&
        reviewsQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={reviewsQuery.error.message}
            onRetry={() => void reviewsQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load reviews"
            error={reviewsQuery.error}
            onRetry={() => void reviewsQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const reviews = reviewsQuery.data.data;
  const projects = projectsQuery.data?.data ?? [];
  const hasActiveFilter =
    verdictFilter !== 'ALL' || Boolean(urlProjectId) || Boolean(searchQuery.trim());

  return (
    <div className="space-y-5">
      <PageHeader
        title="Reviews"
        description="Technical review outcomes, evaluated criteria, severity-ranked findings, and recommendations."
        actions={
          <Button
            size="sm"
            variant="secondary"
            onClick={() => void reviewsQuery.refetch()}
            disabled={reviewsQuery.isFetching}
          >
            <RefreshCw
              aria-hidden="true"
              className={`h-3.5 w-3.5 ${reviewsQuery.isFetching ? 'animate-spin' : ''}`}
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
            Search
          </label>
          <div className="relative">
            <Search
              aria-hidden="true"
              className="pointer-events-none absolute left-2.5 top-2 h-4 w-4 text-[var(--dg-text-muted)]"
            />
            <Input
              id="review-search-input"
              type="search"
              placeholder="Review ID, task ID, title, or summary…"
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
            Verdict
          </label>
          <select
            id="review-verdict-filter"
            aria-label="Filter by review verdict"
            value={verdictFilter}
            onChange={(event) => updateParam('verdict', event.target.value)}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[12px] text-[var(--dg-text-primary)]"
          >
            <option value="ALL">ALL VERDICTS</option>
            {VERDICT_OPTIONS.map((verdict) => (
              <option key={verdict} value={verdict}>
                {verdict}
              </option>
            ))}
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

      {reviews.length === 0 ? (
        <EmptyState
          title="No reviews found"
          description={
            hasActiveFilter
              ? 'No reviews match the active filters.'
              : 'Completed technical reviews from the Reviewer agent appear here.'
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
          title="Review Reports"
          subtitle={`${reviews.length} review report(s) available`}
        >
          <div className="overflow-x-auto">
            <table className="w-full border-collapse text-left text-[12px]">
              <thead>
                <tr className="border-b border-[var(--dg-border-subtle)] text-[11px] uppercase tracking-wider text-[var(--dg-text-muted)]">
                  <th className="py-2 pr-3 font-medium">Review</th>
                  <th className="py-2 pr-3 font-medium">Task &amp; Summary</th>
                  <th className="py-2 pr-3 font-medium">Verdict</th>
                  <th className="py-2 pr-3 font-medium">Findings</th>
                  <th className="py-2 pr-3 font-medium">Reviewed</th>
                  <th className="py-2 text-right font-medium">Inspect</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--dg-border-subtle)]">
                {reviews.map((review) => (
                  <tr key={review.id} className="hover:bg-[var(--dg-bg-subtle)]/50">
                    <td className="py-3 pr-3 align-top font-mono text-[var(--dg-text-primary)]">
                      <Link
                        to={`/reviews/${review.id}`}
                        className="hover:text-[var(--dg-accent)] hover:underline"
                      >
                        {review.id}
                      </Link>
                      <div className="mt-0.5 text-[11px] text-[var(--dg-text-muted)]">
                        {review.projectName}
                      </div>
                    </td>
                    <td className="py-3 pr-3 align-top">
                      <div className="flex items-center gap-1.5">
                        <Link
                          to={`/tasks/${review.taskId}`}
                          className="font-mono text-[11px] text-[var(--dg-accent)] hover:underline"
                        >
                          {review.taskId}
                        </Link>
                        <span className="font-medium text-[var(--dg-text-primary)]">
                          {review.taskTitle}
                        </span>
                      </div>
                      <p className="mt-1 line-clamp-2 max-w-xl text-[var(--dg-text-secondary)]">
                        {review.summary}
                      </p>
                    </td>
                    <td className="py-3 pr-3 align-top">
                      <VerdictBadge verdict={review.verdict} />
                    </td>
                    <td className="py-3 pr-3 align-top">
                      <div className="flex flex-wrap gap-1.5">
                        {review.criticalCount > 0 && (
                          <Badge tone="danger" mono>
                            <AlertCircle aria-hidden="true" className="h-3 w-3" />
                            {review.criticalCount} critical
                          </Badge>
                        )}
                        {review.warningCount > 0 && (
                          <Badge tone="warning" mono>
                            <AlertTriangle aria-hidden="true" className="h-3 w-3" />
                            {review.warningCount} warning
                          </Badge>
                        )}
                        {review.observationCount > 0 && (
                          <Badge tone="neutral" mono>
                            <Info aria-hidden="true" className="h-3 w-3" />
                            {review.observationCount} obs
                          </Badge>
                        )}
                        {review.criticalCount === 0 &&
                          review.warningCount === 0 &&
                          review.observationCount === 0 && (
                            <Badge tone="success" mono>
                              0 findings
                            </Badge>
                          )}
                      </div>
                    </td>
                    <td className="py-3 pr-3 align-top font-mono tabular-nums text-[var(--dg-text-muted)]">
                      {formatShortTimestamp(review.createdAt)}
                    </td>
                    <td className="py-3 align-top text-right">
                      <Link
                        to={`/reviews/${review.id}`}
                        className="inline-flex h-7 items-center gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)] hover:bg-[var(--dg-bg-subtle)]"
                      >
                        Report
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
    </div>
  );
}
