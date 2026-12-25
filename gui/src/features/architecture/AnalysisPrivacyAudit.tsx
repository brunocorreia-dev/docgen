import { ChevronDown, ChevronRight, ShieldCheck } from 'lucide-react';
import { useEffect, useId, useState } from 'react';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { formatBytes } from '@/lib/format';
import type { AnalysisReport } from '@/types/domain';

export const AUDIT_INITIAL_VISIBLE_COUNT = 12;

export interface AnalysisPrivacyAuditProps {
  analysisId: string;
  context: AnalysisReport['context'];
}

/**
 * Complete Model Context & Privacy Audit presenter (OpenAPI 0.7.0-draft `AnalysisReport.context`,
 * P3-01):
 * - Preserves all summary counters (included, excluded, bytes, redactions, backend truncation).
 * - Exposes every included file (`path`, `bytes`, `redactions`) via an accessible expandable list.
 * - Exposes every excluded file (`path`, `reason`) with explicit partial-view disclosure and a
 *   "Show all" toggle whenever more than 12 records exist.
 * - Clearly distinguishes backend truncation (`context.truncated`) from GUI list collapsing.
 * - Renders all paths and reasons strictly as untrusted text without fetching file contents.
 */
export function AnalysisPrivacyAudit({ analysisId, context }: AnalysisPrivacyAuditProps) {
  const includedPanelId = useId();
  const excludedListId = useId();

  const [includedExpanded, setIncludedExpanded] = useState(false);
  const [showAllIncluded, setShowAllIncluded] = useState(false);
  const [showAllExcluded, setShowAllExcluded] = useState(false);

  useEffect(() => {
    setIncludedExpanded(false);
    setShowAllIncluded(false);
    setShowAllExcluded(false);
  }, [analysisId]);

  const totalIncluded = context.included.length;
  const totalExcluded = context.excluded.length;

  const visibleIncluded = showAllIncluded
    ? context.included
    : context.included.slice(0, AUDIT_INITIAL_VISIBLE_COUNT);
  const hiddenIncludedCount = Math.max(0, totalIncluded - visibleIncluded.length);

  const visibleExcluded = showAllExcluded
    ? context.excluded
    : context.excluded.slice(0, AUDIT_INITIAL_VISIBLE_COUNT);
  const hiddenExcludedCount = Math.max(0, totalExcluded - visibleExcluded.length);

  return (
    <section
      aria-label="Model Context and Privacy Audit"
      className="space-y-3 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-3"
    >
      {/* Summary bar */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
          <ShieldCheck aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-success)]" />
          Model Context &amp; Privacy Audit
        </p>
        <div className="flex flex-wrap gap-1.5">
          <Badge tone="neutral" mono>
            {totalIncluded} included
          </Badge>
          <Badge tone="neutral" mono>
            {totalExcluded} excluded
          </Badge>
          <Badge tone="neutral" mono>
            {formatBytes(context.bytes)}
          </Badge>
          <Badge tone={context.redactions > 0 ? 'warning' : 'success'} mono>
            {context.redactions} redaction(s)
          </Badge>
          {context.truncated && (
            <Badge tone="warning" mono>
              TRUNCATED
            </Badge>
          )}
        </div>
      </div>

      {/* Explicit backend truncation disclosure (distinct from GUI list collapsing) */}
      {context.truncated && (
        <div
          role="note"
          className="rounded-[var(--dg-radius-sm)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/30 px-2.5 py-2 text-[11px] text-[var(--dg-text-secondary)]"
        >
          Backend context truncation active: the backend trimmed repository content to stay within
          the model context budget during analysis. This reflects backend input limits and is
          separate from list collapsing controls in the GUI below.
        </div>
      )}

      {/* Included files audit (`context.included`) */}
      <div className="space-y-2 border-t border-[var(--dg-border-subtle)] pt-2.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <button
            type="button"
            aria-expanded={includedExpanded}
            aria-controls={includedPanelId}
            onClick={() => setIncludedExpanded((prev) => !prev)}
            className="inline-flex items-center gap-1.5 rounded-[var(--dg-radius-sm)] px-1 py-0.5 text-left text-[11px] font-semibold text-[var(--dg-text-primary)] hover:bg-[var(--dg-bg-subtle)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
          >
            {includedExpanded ? (
              <ChevronDown aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-text-muted)]" />
            ) : (
              <ChevronRight
                aria-hidden="true"
                className="h-3.5 w-3.5 text-[var(--dg-text-muted)]"
              />
            )}
            <span>Included files sent to model ({totalIncluded})</span>
          </button>
          <span className="text-[11px] text-[var(--dg-text-muted)]">
            {includedExpanded ? 'Expanded' : 'Collapsed in UI'}
          </span>
        </div>

        <div id={includedPanelId} hidden={!includedExpanded} className="space-y-2">
          {includedExpanded &&
            (totalIncluded === 0 ? (
              <p className="text-[11px] text-[var(--dg-text-muted)]">
                No repository files were included in the model context.
              </p>
            ) : (
              <>
                <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-[var(--dg-text-muted)]">
                  <span>
                    Showing {visibleIncluded.length} of {totalIncluded} included file
                    {totalIncluded === 1 ? '' : 's'}
                    {hiddenIncludedCount > 0
                      ? ` (${hiddenIncludedCount} hidden in UI view)`
                      : ' (complete backend list)'}
                  </span>
                  {totalIncluded > AUDIT_INITIAL_VISIBLE_COUNT && (
                    <Button
                      type="button"
                      size="sm"
                      variant="ghost"
                      onClick={() => setShowAllIncluded((prev) => !prev)}
                    >
                      {showAllIncluded
                        ? 'Show fewer included files'
                        : `Show all ${totalIncluded} included files`}
                    </Button>
                  )}
                </div>

                <ul
                  aria-label="Included files sent to model"
                  className="max-h-72 space-y-1 overflow-y-auto pr-1"
                >
                  {visibleIncluded.map((entry, idx) => (
                    <li
                      key={`${idx}-${entry.path}`}
                      className="flex flex-wrap items-center justify-between gap-2 rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-2 py-1 text-[11px]"
                    >
                      <span className="min-w-0 flex-1 break-all font-mono text-[var(--dg-text-primary)]">
                        {entry.path}
                      </span>
                      <div className="flex shrink-0 items-center gap-1.5 font-mono tabular-nums text-[var(--dg-text-muted)]">
                        <span>{formatBytes(entry.bytes)}</span>
                        <span>·</span>
                        <span
                          className={
                            entry.redactions > 0
                              ? 'font-medium text-[var(--dg-warning)]'
                              : 'text-[var(--dg-text-muted)]'
                          }
                        >
                          {entry.redactions} redaction{entry.redactions === 1 ? '' : 's'}
                        </span>
                      </div>
                    </li>
                  ))}
                </ul>
              </>
            ))}
        </div>
      </div>

      {/* Excluded files audit (`context.excluded`) */}
      <div className="space-y-2 border-t border-[var(--dg-border-subtle)] pt-2.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <p className="text-[11px] font-semibold text-[var(--dg-text-primary)]">
            Held back from model ({totalExcluded})
          </p>
          {totalExcluded > 0 && (
            <span className="text-[11px] text-[var(--dg-text-muted)]">
              Showing {visibleExcluded.length} of {totalExcluded} excluded file
              {totalExcluded === 1 ? '' : 's'}
              {hiddenExcludedCount > 0 ? ` (${hiddenExcludedCount} hidden in UI view)` : ''}
            </span>
          )}
        </div>

        {totalExcluded === 0 ? (
          <p className="text-[11px] text-[var(--dg-text-muted)]">
            No files were excluded from the model context.
          </p>
        ) : (
          <>
            <ul
              id={excludedListId}
              aria-label="Excluded files held back from model"
              className="max-h-72 flex flex-wrap gap-1.5 overflow-y-auto pr-1"
            >
              {visibleExcluded.map((ex, idx) => (
                <li
                  key={`${idx}-${ex.reason}-${ex.path}`}
                  className="max-w-full break-all rounded border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-1.5 py-0.5 font-mono text-[11px] text-[var(--dg-text-secondary)]"
                >
                  {ex.path} ({ex.reason})
                </li>
              ))}
            </ul>

            {totalExcluded > AUDIT_INITIAL_VISIBLE_COUNT && (
              <div className="flex items-center justify-between gap-2 pt-0.5">
                <Button
                  type="button"
                  size="sm"
                  variant="secondary"
                  aria-expanded={showAllExcluded}
                  aria-controls={excludedListId}
                  onClick={() => setShowAllExcluded((prev) => !prev)}
                >
                  {showAllExcluded
                    ? 'Show fewer excluded files'
                    : `Show all ${totalExcluded} excluded files`}
                </Button>
              </div>
            )}
          </>
        )}
      </div>
    </section>
  );
}
