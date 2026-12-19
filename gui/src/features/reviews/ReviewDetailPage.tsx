import {
  AlertCircle,
  AlertTriangle,
  ArrowLeft,
  CheckCircle2,
  FileCode2,
  Info,
  Lightbulb,
  ListChecks,
  XCircle,
} from 'lucide-react';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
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
import { Panel } from '@/components/ui/Panel';
import { useReviewDetail } from '@/hooks/useReviews';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import type { TaskIssueSeverity } from '@/types/domain';
import { VerdictBadge } from './ReviewsPage';

const SEVERITY_ORDER: Record<TaskIssueSeverity, number> = {
  CRITICAL: 0,
  WARNING: 1,
  OBSERVATION: 2,
};

function findingVisual(severity: TaskIssueSeverity): {
  tone: NonNullable<BadgeProps['tone']>;
  borderClass: string;
  bgClass: string;
} {
  switch (severity) {
    case 'CRITICAL':
      return {
        tone: 'danger',
        borderClass: 'border-[var(--dg-danger-border)] border-l-2 border-l-[var(--dg-danger)]',
        bgClass: 'bg-[var(--dg-danger-bg)]/40',
      };
    case 'WARNING':
      return {
        tone: 'warning',
        borderClass: 'border-[var(--dg-warning-border)] border-l-2 border-l-[var(--dg-warning)]',
        bgClass: 'bg-[var(--dg-warning-bg)]/30',
      };
    case 'OBSERVATION':
      return {
        tone: 'neutral',
        borderClass: 'border-[var(--dg-border-subtle)] border-l-2 border-l-[var(--dg-border-strong)]',
        bgClass: 'bg-[var(--dg-bg-canvas)]',
      };
  }
}

/**
 * Detailed review report (/reviews/:reviewId).
 * Visually separates CRITICAL issues, WARNINGs, and OBSERVATIONs so engineers can
 * triage blocking defects before non-blocking notes.
 */
export function ReviewDetailPage() {
  const { reviewId } = useParams<{ reviewId: string }>();
  const { baseUrl } = useWorkspace();
  const reviewQuery = useReviewDetail(reviewId);
  const [severityFilter, setSeverityFilter] = useState<TaskIssueSeverity | 'ALL'>('ALL');

  if (reviewQuery.isPending) {
    return (
      <div>
        <PageHeader title="Review Report" description="Loading review findings and criteria…" />
        <LoadingState label="Loading review report…" />
      </div>
    );
  }

  if (reviewQuery.isError) {
    return (
      <div className="space-y-4">
        <Link
          to="/reviews"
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
            title="Could not load review report"
            error={reviewQuery.error}
            onRetry={() => void reviewQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const review = reviewQuery.data.data;
  const sortedFindings = [...review.findings].sort(
    (a, b) => SEVERITY_ORDER[a.severity] - SEVERITY_ORDER[b.severity],
  );
  const visibleFindings =
    severityFilter === 'ALL'
      ? sortedFindings
      : sortedFindings.filter((finding) => finding.severity === severityFilter);

  const passedCriteria = review.evaluatedCriteria.filter((c) => c.passed).length;

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Link
          to="/reviews"
          className="inline-flex items-center gap-1.5 text-[12px] text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)]"
        >
          <ArrowLeft aria-hidden="true" className="h-3.5 w-3.5" />
          Back to Reviews
        </Link>
        <div className="flex flex-wrap items-center gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
          <span>{review.id}</span>
          <span>·</span>
          <Link to={`/tasks/${review.taskId}`} className="text-[var(--dg-accent)] hover:underline">
            {review.taskId}
          </Link>
          <span>·</span>
          <Link
            to={`/projects/${review.projectId}`}
            className="text-[var(--dg-text-secondary)] hover:text-[var(--dg-accent)] hover:underline"
          >
            {review.projectName}
          </Link>
          <span>·</span>
          <span className="tabular-nums">{formatShortTimestamp(review.createdAt)}</span>
        </div>
      </div>

      <PageHeader
        title={`Review ${review.id} — ${review.taskTitle}`}
        description={`Evaluated by ${review.reviewerAgent} on ${formatShortTimestamp(review.createdAt)}`}
        actions={<VerdictBadge verdict={review.verdict} />}
      />

      {/* Summary & Criteria */}
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-3">
        <Panel className="xl:col-span-2" title="Summary">
          <p className="text-[13px] leading-6 text-[var(--dg-text-primary)]">{review.summary}</p>
          <div className="mt-4 flex flex-wrap gap-2">
            <Badge tone={review.criticalCount > 0 ? 'danger' : 'neutral'} mono>
              CRITICAL: {review.criticalCount}
            </Badge>
            <Badge tone={review.warningCount > 0 ? 'warning' : 'neutral'} mono>
              WARNING: {review.warningCount}
            </Badge>
            <Badge tone="neutral" mono>
              OBSERVATION: {review.observationCount}
            </Badge>
          </div>
        </Panel>

        <Panel
          title="Evaluated Criteria"
          subtitle={`${passedCriteria} of ${review.evaluatedCriteria.length} passed`}
          action={<ListChecks aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          {review.evaluatedCriteria.length === 0 ? (
            <EmptyState
              title="No criteria listed"
              description="No explicit acceptance criteria were attached to this review."
            />
          ) : (
            <ul className="space-y-2.5 text-[12px]">
              {review.evaluatedCriteria.map((criterion) => (
                <li key={criterion.id} className="flex items-start gap-2">
                  {criterion.passed ? (
                    <CheckCircle2
                      aria-hidden="true"
                      className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-success)]"
                    />
                  ) : (
                    <XCircle
                      aria-hidden="true"
                      className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-danger)]"
                    />
                  )}
                  <div className="min-w-0">
                    <p className="text-[var(--dg-text-primary)]">{criterion.label}</p>
                    {criterion.notes && (
                      <p className="mt-0.5 text-[11px] text-[var(--dg-text-muted)]">
                        {criterion.notes}
                      </p>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          )}
        </Panel>
      </div>

      {/* Findings with severity hierarchy */}
      <Panel
        title="Findings"
        subtitle="Ordered by severity: critical defects first, followed by warnings and observations"
        action={
          <div className="flex flex-wrap gap-1">
            {(['ALL', 'CRITICAL', 'WARNING', 'OBSERVATION'] as const).map((sev) => (
              <Button
                key={sev}
                size="sm"
                variant={severityFilter === sev ? 'primary' : 'ghost'}
                onClick={() => setSeverityFilter(sev)}
              >
                {sev}
              </Button>
            ))}
          </div>
        }
      >
        {visibleFindings.length === 0 ? (
          <EmptyState
            title="No findings in this category"
            description={
              review.findings.length === 0
                ? 'Reviewer reported no defects or observations.'
                : 'Switch severity filter to inspect other findings.'
            }
          />
        ) : (
          <ul className="space-y-3" aria-label="Review findings">
            {visibleFindings.map((finding) => {
              const style = findingVisual(finding.severity);
              return (
                <li
                  key={finding.id}
                  data-finding-severity={finding.severity}
                  className={`rounded-[var(--dg-radius-md)] border p-3.5 text-[12px] ${style.borderClass} ${style.bgClass}`}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-center gap-2 font-medium text-[var(--dg-text-primary)]">
                      {finding.severity === 'CRITICAL' ? (
                        <AlertCircle aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
                      ) : finding.severity === 'WARNING' ? (
                        <AlertTriangle aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-warning)]" />
                      ) : (
                        <Info aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-text-secondary)]" />
                      )}
                      <span>{finding.title}</span>
                    </div>
                    <Badge tone={style.tone} mono>
                      {finding.severity}
                    </Badge>
                  </div>

                  <p className="mt-1.5 text-[var(--dg-text-secondary)]">{finding.description}</p>

                  {finding.filePath && (
                    <p className="mt-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
                      {finding.filePath}
                      {finding.line != null ? `:${finding.line}` : ''}
                    </p>
                  )}

                  {finding.recommendation && (
                    <div className="mt-2 rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-2.5 py-2 text-[12px] text-[var(--dg-text-primary)]">
                      <span className="font-mono text-[11px] font-semibold text-[var(--dg-accent)]">
                        Recommendation:{' '}
                      </span>
                      {finding.recommendation}
                    </div>
                  )}
                </li>
              );
            })}
          </ul>
        )}
      </Panel>

      {/* Related Files & Overall Recommendations */}
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
        <Panel
          title="Related Files"
          subtitle="Repository paths covered by this review"
          action={<FileCode2 aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          {review.relatedFiles.length === 0 ? (
            <EmptyState
              title="No related files listed"
              description="No repository files were associated with this review."
            />
          ) : (
            <ul className="divide-y divide-[var(--dg-border-subtle)] font-mono text-[12px]">
              {review.relatedFiles.map((file) => (
                <li key={file} className="py-2 first:pt-0 last:pb-0 text-[var(--dg-text-primary)]">
                  {file}
                </li>
              ))}
            </ul>
          )}
        </Panel>

        <Panel
          title="Recommendations"
          subtitle="Actionable next steps from Reviewer"
          action={<Lightbulb aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          {review.recommendations.length === 0 ? (
            <EmptyState
              title="No additional recommendations"
              description="Reviewer did not record extra follow-up actions."
            />
          ) : (
            <ul className="space-y-2 text-[12px] text-[var(--dg-text-secondary)]">
              {review.recommendations.map((rec, idx) => (
                <li key={idx} className="flex items-start gap-2">
                  <span className="font-mono text-[var(--dg-accent)]">{idx + 1}.</span>
                  <span className="text-[var(--dg-text-primary)]">{rec}</span>
                </li>
              ))}
            </ul>
          )}
        </Panel>
      </div>
    </div>
  );
}
