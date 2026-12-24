import { ArrowRight, RefreshCw, ShieldCheck } from 'lucide-react';
import { Link } from 'react-router-dom';
import { EmptyState, ErrorState, LoadingState } from '@/components/feedback/StateViews';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Panel } from '@/components/ui/Panel';
import { useRequestTaskReview, useTaskReviews } from '@/hooks/useReviews';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import { buildTaskReviewKey, type TaskStatus } from '@/types/domain';
import { ReviewStatusBadge } from './ReviewComponents';

export interface TaskReviewsSectionProps {
  taskId: string;
  taskStatus: TaskStatus;
}

/**
 * Embedded Reviews panel on TaskDetailPage backed by OpenAPI 0.7.0-draft
 * `GET /api/v1/tasks/{taskId}/reviews` and `POST /api/v1/tasks/{taskId}/reviews`.
 */
export function TaskReviewsSection({ taskId, taskStatus }: TaskReviewsSectionProps) {
  const reviewsQuery = useTaskReviews(taskId);
  const requestReviewMutation = useRequestTaskReview(taskId);

  const isTaskFinished =
    taskStatus === 'COMPLETED' || taskStatus === 'FAILED' || taskStatus === 'CANCELLED';
  const reviewsUnavailableOnServer =
    reviewsQuery.isError &&
    isApiError(reviewsQuery.error) &&
    (reviewsQuery.error.kind === 'NOT_FOUND' || reviewsQuery.error.status === 405);
  const reviews = reviewsQuery.data?.data ?? [];
  const hasRunningReview = reviews.some((r) => r.state === 'RUNNING');
  const latestReview = reviews.length > 0 ? reviews[reviews.length - 1] : null;
  const canRequestReview = isTaskFinished && !hasRunningReview && !reviewsUnavailableOnServer;

  return (
    <Panel
      title="Reviews"
      subtitle={
        reviews.length > 0
          ? `${reviews.length} review(s) recorded — showing latest (#${latestReview!.number}) first`
          : 'Task-scoped technical reviews (GET /api/v1/tasks/{taskId}/reviews)'
      }
      action={
        <div className="flex items-center gap-2">
          {canRequestReview && (
            <Button
              size="sm"
              variant="secondary"
              disabled={requestReviewMutation.isPending}
              onClick={() => {
                requestReviewMutation.reset();
                requestReviewMutation.mutate();
              }}
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${requestReviewMutation.isPending ? 'animate-spin' : ''}`}
              />
              Request New Review
            </Button>
          )}
          <ShieldCheck aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />
        </div>
      }
    >
      <div className="space-y-3">
        {requestReviewMutation.isError && (
          <ErrorState
            title="Could not request a new review"
            error={requestReviewMutation.error}
          />
        )}

        {reviewsQuery.isPending ? (
          <LoadingState label="Loading task reviews…" />
        ) : reviewsUnavailableOnServer ? (
          <EmptyState
            title="Reviews endpoint unavailable on this Backend version"
            description="Task-scoped reviews (GET /api/v1/tasks/{taskId}/reviews) require DocGen API 0.7.0-draft (phase B7.3). Earlier servers (such as 0.6.0-draft) do not expose this endpoint."
          />
        ) : reviewsQuery.isError ? (
          <ErrorState
            title="Could not load task reviews"
            error={reviewsQuery.error}
            onRetry={() => void reviewsQuery.refetch()}
          />
        ) : reviews.length === 0 ? (
          <EmptyState
            title="No reviews for this task yet"
            description={
              isTaskFinished
                ? 'This task finished without a review or changed no files. Request a new review if the task modified repository files.'
                : 'A technical review runs automatically after execution steps that change repository files.'
            }
          />
        ) : (
          <ul className="space-y-2.5" aria-label="Task reviews list">
            {[...reviews].reverse().map((review, idx) => {
              const highCount = review.findings.filter((f) => f.severity === 'HIGH').length;
              const docgenCount = review.findings.filter((f) => f.source === 'DOCGEN').length;
              const modelCount = review.findings.filter((f) => f.source === 'MODEL').length;

              return (
                <li
                  key={buildTaskReviewKey(review.taskId, review.number)}
                  className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px]"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2">
                      <Link
                        to={`/tasks/${encodeURIComponent(review.taskId)}/reviews/${review.number}`}
                        className="font-mono font-semibold text-[var(--dg-accent)] hover:underline"
                      >
                        Review #{review.number}
                      </Link>
                      {idx === 0 && (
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
                    <span className="font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
                      {formatShortTimestamp(review.finishedAt ?? review.startedAt)}
                    </span>
                  </div>

                  {review.state === 'FAILED' ? (
                    <p className="mt-1.5 text-[var(--dg-danger)]">
                      Not reviewed: {review.failure?.code ? `[${review.failure.code}] ` : ''}
                      {review.failure?.message ?? 'Review failed.'}
                    </p>
                  ) : review.state === 'RUNNING' ? (
                    <p className="mt-1.5 text-[var(--dg-text-secondary)]">
                      Review in progress with model <span className="font-mono">{review.model}</span>…
                    </p>
                  ) : (
                    <p className="mt-1.5 whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
                      {review.summary ?? 'No summary provided.'}
                    </p>
                  )}

                  <div className="mt-2 flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <Badge tone="neutral" mono>
                        model: {review.model}
                      </Badge>
                      <Badge tone={highCount > 0 ? 'danger' : 'neutral'} mono>
                        HIGH: {highCount}
                      </Badge>
                      <Badge tone="info" mono>
                        DOCGEN: {docgenCount}
                      </Badge>
                      <Badge tone="neutral" mono>
                        MODEL: {modelCount}
                      </Badge>
                    </div>
                    <Link
                      to={`/tasks/${encodeURIComponent(review.taskId)}/reviews/${review.number}`}
                      className="inline-flex items-center gap-1 font-mono text-[11px] text-[var(--dg-accent)] hover:underline"
                    >
                      Open Report
                      <ArrowRight aria-hidden="true" className="h-3 w-3" />
                    </Link>
                  </div>
                </li>
              );
            })}
          </ul>
        )}
      </div>
    </Panel>
  );
}
