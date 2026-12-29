import {
  AlertCircle,
  AlertTriangle,
  Bot,
  Clock,
  Info,
  ShieldAlert,
  ShieldCheck,
  XCircle,
} from 'lucide-react';
import { useState } from 'react';
import { EmptyState } from '@/components/feedback/StateViews';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Panel } from '@/components/ui/Panel';
import { formatShortTimestamp } from '@/lib/format';
import type {
  ReviewFinding,
  ReviewFindingSeverity,
  ReviewFindingSource,
  TaskReview,
} from '@/types/domain';

/**
 * Renders the authoritative review outcome badge based on `Review.state` and
 * Backend-computed `Review.verdict`. Never renders a FAILED or RUNNING review as APPROVED.
 */
export function ReviewStatusBadge({ review }: { review: TaskReview }) {
  if (review.state === 'RUNNING') {
    return (
      <Badge tone="info" mono>
        <Clock aria-hidden="true" className="h-3 w-3 shrink-0" />
        RUNNING
      </Badge>
    );
  }

  if (review.state === 'FAILED') {
    return (
      <Badge tone="danger" mono>
        <XCircle aria-hidden="true" className="h-3 w-3 shrink-0" />
        NOT REVIEWED · FAILED
      </Badge>
    );
  }

  if (review.verdict === 'APPROVED') {
    return (
      <Badge tone="success" mono>
        <ShieldCheck aria-hidden="true" className="h-3 w-3 shrink-0" />
        APPROVED
      </Badge>
    );
  }

  if (review.verdict === 'CHANGES_REQUESTED') {
    return (
      <Badge tone="warning" mono>
        <ShieldAlert aria-hidden="true" className="h-3 w-3 shrink-0" />
        CHANGES_REQUESTED
      </Badge>
    );
  }

  return (
    <Badge tone="neutral" mono>
      DONE
    </Badge>
  );
}

function findingVisual(severity: ReviewFindingSeverity): {
  tone: NonNullable<BadgeProps['tone']>;
  borderClass: string;
  bgClass: string;
} {
  switch (severity) {
    case 'HIGH':
      return {
        tone: 'danger',
        borderClass: 'border-[var(--dg-danger-border)] border-l-2 border-l-[var(--dg-danger)]',
        bgClass: 'bg-[var(--dg-danger-bg)]/40',
      };
    case 'MEDIUM':
      return {
        tone: 'warning',
        borderClass: 'border-[var(--dg-warning-border)] border-l-2 border-l-[var(--dg-warning)]',
        bgClass: 'bg-[var(--dg-warning-bg)]/30',
      };
    case 'LOW':
      return {
        tone: 'neutral',
        borderClass:
          'border-[var(--dg-border-subtle)] border-l-2 border-l-[var(--dg-border-strong)]',
        bgClass: 'bg-[var(--dg-bg-canvas)]',
      };
  }
}

export function ReviewFindingItem({
  finding,
  index,
}: {
  finding: ReviewFinding;
  index: number;
}) {
  const style = findingVisual(finding.severity);
  const isDocGen = finding.source === 'DOCGEN';

  return (
    <li
      data-finding-severity={finding.severity}
      data-finding-source={finding.source}
      data-finding-category={finding.category}
      className={`rounded-[var(--dg-radius-md)] border p-3.5 text-[12px] ${style.borderClass} ${style.bgClass}`}
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5">
          {finding.severity === 'HIGH' ? (
            <AlertCircle aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
          ) : finding.severity === 'MEDIUM' ? (
            <AlertTriangle
              aria-hidden="true"
              className="h-4 w-4 shrink-0 text-[var(--dg-warning)]"
            />
          ) : (
            <Info
              aria-hidden="true"
              className="h-4 w-4 shrink-0 text-[var(--dg-text-secondary)]"
            />
          )}
          <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">#{index + 1}</span>
          <Badge tone={isDocGen ? 'info' : 'neutral'} mono>
            {isDocGen ? (
              <>
                <ShieldCheck aria-hidden="true" className="h-3 w-3" />
                DocGen Rule (DOCGEN)
              </>
            ) : (
              <>
                <Bot aria-hidden="true" className="h-3 w-3" />
                Model Finding (MODEL)
              </>
            )}
          </Badge>
          <Badge tone="neutral" mono>
            {finding.category}
          </Badge>
        </div>
        <Badge tone={style.tone} mono>
          {finding.severity}
        </Badge>
      </div>

      {/* Rendered strictly as escaped plain text per docs/api/frontend-integration.md §12 */}
      <p className="mt-2 whitespace-pre-wrap break-words text-[var(--dg-text-primary)]">
        {finding.message}
      </p>

      {/* Path is displayed as plain monospace text (never a link — model paths may not exist). */}
      {finding.path && (
        <p className="mt-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
          File: {finding.path}
        </p>
      )}

      {finding.suggestion && (
        <div className="mt-2 rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-2.5 py-2 text-[12px] text-[var(--dg-text-primary)]">
          <span className="font-mono text-[11px] font-semibold text-[var(--dg-accent)]">
            Suggestion:{' '}
          </span>
          <span className="whitespace-pre-wrap break-words">{finding.suggestion}</span>
        </div>
      )}
    </li>
  );
}

/**
 * Full 0.7.0-draft review report view shared by ReviewDetailPage and detail previews.
 * Preserves Backend finding order, clearly separates deterministic DOCGEN findings from MODEL
 * findings, and never presents an earlier APPROVED review as an automatic current-disk guarantee.
 */
export function ReviewReportContent({ review }: { review: TaskReview }) {
  const [severityFilter, setSeverityFilter] = useState<ReviewFindingSeverity | 'ALL'>('ALL');
  const [sourceFilter, setSourceFilter] = useState<ReviewFindingSource | 'ALL'>('ALL');
  const [groupByFile, setGroupByFile] = useState(false);

  const highCount = review.findings.filter((f) => f.severity === 'HIGH').length;
  const mediumCount = review.findings.filter((f) => f.severity === 'MEDIUM').length;
  const lowCount = review.findings.filter((f) => f.severity === 'LOW').length;
  const docgenCount = review.findings.filter((f) => f.source === 'DOCGEN').length;
  const modelCount = review.findings.filter((f) => f.source === 'MODEL').length;

  const visibleFindings = review.findings.filter((finding) => {
    if (severityFilter !== 'ALL' && finding.severity !== severityFilter) return false;
    if (sourceFilter !== 'ALL' && finding.source !== sourceFilter) return false;
    return true;
  });

  const groupedByFile = groupByFile
    ? Array.from(
        visibleFindings.reduce<Map<string, Array<{ finding: ReviewFinding; originalIndex: number }>>>(
          (acc, finding, idx) => {
            const key = finding.path ?? '(General / No file specified)';
            const list = acc.get(key) ?? [];
            list.push({ finding, originalIndex: idx });
            acc.set(key, list);
            return acc;
          },
          new Map(),
        ),
      )
    : [];

  return (
    <div className="space-y-5">
      {/* State-specific banner */}
      {review.state === 'RUNNING' && (
        <div
          role="status"
          className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] p-4 text-[13px]"
        >
          <p className="font-semibold text-[var(--dg-text-primary)]">
            Review #{review.number} is currently running
          </p>
          <p className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
            The Reviewer agent is comparing the pre-execution baseline against the current files on
            disk using model <span className="font-mono">{review.model}</span>. This view refreshes
            automatically when <span className="font-mono">review.finished</span> arrives.
          </p>
        </div>
      )}

      {review.state === 'FAILED' && (
        <div
          role="alert"
          className="rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]/45 p-4 text-[13px]"
        >
          <p className="font-semibold text-[var(--dg-text-primary)]">
            Not reviewed — Review #{review.number} failed
          </p>
          {review.failure ? (
            <p className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
              <span className="font-mono font-semibold text-[var(--dg-danger)]">
                [{review.failure.code}]
              </span>{' '}
              {review.failure.message}
            </p>
          ) : (
            <p className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
              The Reviewer could not complete this review. No approval verdict was issued.
            </p>
          )}
          <p className="mt-2 text-[11px] text-[var(--dg-text-muted)]">
            A failed review does not fail the task and is never treated as approved. Deterministic
            DocGen rule findings recorded before the failure remain listed below.
          </p>
        </div>
      )}

      {review.state === 'DONE' && (
        <div
          role="note"
          className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-3.5 text-[12px] text-[var(--dg-text-secondary)]"
        >
          <p className="font-medium text-[var(--dg-text-primary)]">
            Evidence &amp; verdict scope (Review #{review.number})
          </p>
          <p className="mt-1">
            {review.verdict === 'APPROVED'
              ? 'Verdict APPROVED means DocGen Core computed no HIGH-severity model findings at the time this review ran — not that the changes are guaranteed bug-free or that current files on disk still match the reviewed snapshot.'
              : 'Verdict CHANGES_REQUESTED was computed by DocGen Core because at least one HIGH-severity model finding was reported. Earlier reviews only reflect the files present when they ran.'}
          </p>
        </div>
      )}

      {/* Summary & Metadata */}
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-3">
        <Panel className="xl:col-span-2" title="Summary">
          {review.summary ? (
            <p className="whitespace-pre-wrap break-words text-[13px] leading-6 text-[var(--dg-text-primary)]">
              {review.summary}
            </p>
          ) : (
            <p className="text-[12px] text-[var(--dg-text-muted)]">
              {review.state === 'RUNNING'
                ? 'Summary will appear once the Reviewer finishes.'
                : 'No model summary was produced for this review.'}
            </p>
          )}

          <div className="mt-4 flex flex-wrap gap-2">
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
        </Panel>

        <Panel title="Review Metadata">
          <dl className="space-y-2 text-[12px]">
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Review Number</dt>
              <dd className="font-mono text-[var(--dg-text-primary)]">#{review.number}</dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">State</dt>
              <dd className="font-mono text-[var(--dg-text-primary)]">{review.state}</dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Verdict</dt>
              <dd className="font-mono text-[var(--dg-text-primary)]">
                {review.verdict ?? 'None'}
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Trigger</dt>
              <dd className="font-mono text-[var(--dg-text-primary)]">
                {review.requested ? 'User-requested' : 'Automatic execution review'}
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Model</dt>
              <dd className="font-mono text-[var(--dg-text-primary)]">{review.model}</dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Started</dt>
              <dd className="font-mono tabular-nums text-[var(--dg-text-secondary)]">
                {formatShortTimestamp(review.startedAt)}
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Finished</dt>
              <dd className="font-mono tabular-nums text-[var(--dg-text-secondary)]">
                {review.finishedAt ? formatShortTimestamp(review.finishedAt) : 'In progress'}
              </dd>
            </div>
          </dl>
        </Panel>
      </div>

      {/* Findings in authoritative Backend order */}
      <Panel
        title={`Findings (${review.findings.length})`}
        subtitle="Preserves Backend priority order; distinguishes deterministic DocGen rules from model findings"
        action={
          <div className="flex flex-wrap items-center gap-2">
            <div className="flex flex-wrap gap-1" role="group" aria-label="Filter by severity">
              {(['ALL', 'HIGH', 'MEDIUM', 'LOW'] as const).map((sev) => (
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
            <div className="flex flex-wrap gap-1" role="group" aria-label="Filter by source">
              {(['ALL', 'MODEL', 'DOCGEN'] as const).map((src) => (
                <Button
                  key={src}
                  size="sm"
                  variant={sourceFilter === src ? 'primary' : 'ghost'}
                  onClick={() => setSourceFilter(src)}
                >
                  {src === 'ALL' ? 'ALL SOURCES' : src}
                </Button>
              ))}
            </div>
            <Button
              size="sm"
              variant={groupByFile ? 'primary' : 'secondary'}
              aria-pressed={groupByFile}
              onClick={() => setGroupByFile((prev) => !prev)}
            >
              {groupByFile ? 'Grouped by file' : 'Group by file'}
            </Button>
          </div>
        }
      >
        {visibleFindings.length === 0 ? (
          <EmptyState
            title="No findings matching filter"
            description={
              review.findings.length === 0
                ? review.state === 'RUNNING'
                  ? 'Findings will populate once the review completes.'
                  : 'No findings were reported for this review.'
                : 'Adjust the severity or source filters to inspect other findings.'
            }
          />
        ) : groupByFile ? (
          <div className="space-y-4">
            {groupedByFile.map(([filePath, entries]) => (
              <div key={filePath} className="space-y-2">
                <div className="flex items-center justify-between gap-2 border-b border-[var(--dg-border-subtle)] pb-1">
                  <span className="font-mono text-[12px] font-semibold text-[var(--dg-text-primary)]">
                    {filePath}
                  </span>
                  <Badge tone="neutral" mono>
                    {entries.length}
                  </Badge>
                </div>
                <ul className="space-y-2.5" aria-label={`Findings for ${filePath}`}>
                  {entries.map(({ finding, originalIndex }) => (
                    <ReviewFindingItem
                      key={`${finding.source}-${finding.category}-${finding.severity}-${originalIndex}`}
                      finding={finding}
                      index={originalIndex}
                    />
                  ))}
                </ul>
              </div>
            ))}
          </div>
        ) : (
          <ul className="space-y-3" aria-label="Review findings">
            {visibleFindings.map((finding, idx) => (
              <ReviewFindingItem
                key={`${finding.source}-${finding.category}-${finding.severity}-${finding.path ?? 'none'}-${idx}`}
                finding={finding}
                index={idx}
              />
            ))}
          </ul>
        )}
      </Panel>
    </div>
  );
}
