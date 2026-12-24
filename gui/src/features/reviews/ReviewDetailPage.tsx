import { ArrowLeft, RefreshCw, ShieldCheck } from 'lucide-react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  BackendUnavailableState,
  ErrorState,
  LoadingState,
} from '@/components/feedback/StateViews';
import { PageHeader } from '@/components/shared/PageHeader';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { useRequestTaskReview, useTaskReviewDetail } from '@/hooks/useReviews';
import { useTaskDetail } from '@/hooks/useTasks';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import { ReviewReportContent, ReviewStatusBadge } from './ReviewComponents';

function parseReviewNumber(raw: string | undefined): number | null {
  if (!raw || !/^\d+$/.test(raw)) return null;
  const parsed = Number.parseInt(raw, 10);
  return Number.isSafeInteger(parsed) && parsed >= 1 ? parsed : null;
}

/**
 * Detailed task-scoped review report (`/tasks/:taskId/reviews/:reviewNumber`).
 * Review identity always combines `taskId` and `reviewNumber` so identical review
 * numbers from different tasks never collide in routing, queries, or UI state.
 */
export function ReviewDetailPage() {
  const { taskId, reviewNumber: rawNumber } = useParams<{
    taskId: string;
    reviewNumber: string;
  }>();
  const navigate = useNavigate();
  const { baseUrl } = useWorkspace();

  const reviewNumber = parseReviewNumber(rawNumber);
  const reviewQuery = useTaskReviewDetail(taskId, reviewNumber);
  const taskQuery = useTaskDetail(taskId);
  const requestReviewMutation = useRequestTaskReview(taskId ?? '');

  if (!taskId || reviewNumber === null) {
    return (
      <div className="space-y-4">
        <Link
          to="/reviews"
          className="inline-flex items-center gap-1.5 text-[12px] text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)]"
        >
          <ArrowLeft aria-hidden="true" className="h-3.5 w-3.5" />
          Back to Reviews
        </Link>
        <ErrorState
          title="Invalid review address"
          error={new Error('Review URL must include a valid taskId and positive integer review number.')}
        />
      </div>
    );
  }

  if (reviewQuery.isPending) {
    return (
      <div>
        <PageHeader
          title={`Review #${reviewNumber}`}
          description={`Loading review #${reviewNumber} for task ${taskId}…`}
        />
        <LoadingState label="Loading review report…" />
      </div>
    );
  }

  if (reviewQuery.isError) {
    return (
      <div className="space-y-4">
        <Link
          to={`/reviews?taskId=${encodeURIComponent(taskId)}`}
          className="inline-flex items-center gap-1.5 text-[12px] text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)]"
        >
          <ArrowLeft aria-hidden="true" className="h-3.5 w-3.5" />
          Back to Reviews
        </Link>
        {isApiError(reviewQuery.error) && reviewQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={reviewQuery.error.message}
            onRetry={() => void reviewQuery.refetch()}
          />
        ) : (
          <ErrorState
            title={`Could not load Review #${reviewNumber}`}
            error={reviewQuery.error}
            onRetry={() => void reviewQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const review = reviewQuery.data.data;
  const task = taskQuery.data?.data ?? null;
  const isTaskFinished =
    task !== null &&
    (task.status === 'COMPLETED' || task.status === 'FAILED' || task.status === 'CANCELLED');
  const canRequestNewReview = isTaskFinished && review.state !== 'RUNNING';

  async function handleRequestNewReview() {
    if (!taskId) return;
    requestReviewMutation.reset();
    try {
      const created = await requestReviewMutation.mutateAsync();
      navigate(`/tasks/${encodeURIComponent(taskId)}/reviews/${created.data.number}`);
    } catch {
      // Inline ErrorState displays Backend rejection (e.g. 409 INVALID_STATE or MODEL_NOT_CHOSEN).
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Link
          to={`/reviews?taskId=${encodeURIComponent(review.taskId)}`}
          className="inline-flex items-center gap-1.5 text-[12px] text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)]"
        >
          <ArrowLeft aria-hidden="true" className="h-3.5 w-3.5" />
          Back to Reviews
        </Link>
        <div className="flex flex-wrap items-center gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
          <span>{review.id}</span>
          <span>·</span>
          <Link
            to={`/tasks/${encodeURIComponent(review.taskId)}`}
            className="text-[var(--dg-accent)] hover:underline"
          >
            Task {review.taskId}
          </Link>
          <span>·</span>
          <span className="tabular-nums">
            {formatShortTimestamp(review.finishedAt ?? review.startedAt)}
          </span>
        </div>
      </div>

      <PageHeader
        title={`Review #${review.number} — ${task?.title ?? review.taskId}`}
        description={`Task ${review.taskId} · Execution ${review.executionId} · Model ${review.model}`}
        actions={
          <>
            {review.requested && (
              <Badge tone="neutral" mono>
                USER REQUESTED
              </Badge>
            )}
            <ReviewStatusBadge review={review} />
            <Button
              size="sm"
              variant="secondary"
              onClick={() => void reviewQuery.refetch()}
              disabled={reviewQuery.isFetching}
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${reviewQuery.isFetching ? 'animate-spin' : ''}`}
              />
              Refresh
            </Button>
            {canRequestNewReview && (
              <Button
                size="sm"
                variant="primary"
                disabled={requestReviewMutation.isPending}
                onClick={() => void handleRequestNewReview()}
              >
                <ShieldCheck aria-hidden="true" className="h-3.5 w-3.5" />
                Request New Review
              </Button>
            )}
          </>
        }
      />

      {requestReviewMutation.isError && (
        <ErrorState
          title="Could not request a new review"
          error={requestReviewMutation.error}
        />
      )}

      <ReviewReportContent review={review} />
    </div>
  );
}
