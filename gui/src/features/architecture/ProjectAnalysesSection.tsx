import { AlertCircle, Ban, CheckCircle2, Cpu, Play, RefreshCw, WifiOff } from 'lucide-react';
import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { EmptyState, ErrorState, LoadingState } from '@/components/feedback/StateViews';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import { AnalysisPrivacyAudit } from '@/features/architecture/AnalysisPrivacyAudit';
import {
  isActiveAnalysisState,
  reconcileAnalysisListItem,
  useCancelProjectAnalysis,
  useProjectAnalyses,
  useProjectAnalysis,
  useStartProjectAnalysis,
} from '@/hooks/useArchitecture';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import type { AnalysisState } from '@/types/domain';

const KNOWN_ANALYSIS_STAGES: Record<string, string> = {
  extracting_facts: 'Extracting deterministic facts',
  summarizing: 'Summarizing repository modules',
  combining_summaries: 'Combining summaries',
  generating: 'Generating architectural report',
  retrying_invalid_output: 'Retrying structured output',
  validating: 'Validating report',
  waiting_for_model: 'Waiting for local model',
};

function formatAnalysisStage(stage: string): string {
  // Per OpenAPI 0.7.0-draft AnalysisProgress.stage: show unknown stage values as plain "working".
  return KNOWN_ANALYSIS_STAGES[stage] ?? 'working';
}

function formatRetrySeconds(ms: number | null): string {
  if (!ms || ms <= 0) return 'shortly';
  const sec = Math.max(1, Math.round(ms / 1000));
  return `in ~${sec}s`;
}

function analysisStateTone(state: AnalysisState): NonNullable<BadgeProps['tone']> {
  switch (state) {
    case 'SUCCEEDED':
      return 'success';
    case 'RUNNING':
    case 'PENDING':
      return 'info';
    case 'FAILED':
      return 'danger';
    case 'CANCELLED':
      return 'neutral';
  }
}

function failureGuidance(code: string): string | null {
  switch (code) {
    case 'ENGINE_UNAVAILABLE':
    case 'PROVIDER_UNAVAILABLE':
      return 'Check that the Python AI engine and local Ollama provider are running in System Status / Models.';
    case 'MODEL_NOT_FOUND':
      return 'Install the requested model in Ollama or choose an installed model before retrying.';
    case 'INTERRUPTED':
      return 'DocGen stopped before this analysis completed. You can start a new analysis now.';
    default:
      return null;
  }
}

/**
 * Server-initiated AI project analyses manager (`0.7.0-draft`, docs/api/frontend-integration.md §9):
 * - Lists recent runs (`GET /projects/{id}/analyses`) and auto-selects active or newest run.
 * - Starts an analysis (`POST /projects/{id}/analyses`), handling `409 INVALID_STATE` by focusing
 *   the already-running analysis.
 * - Polls active analyses (`GET .../analyses/{id}`) independently of historical selection,
 *   recovers automatically after transient communication failures via bounded backoff (P2-04),
 *   and synchronizes terminal states (`SUCCEEDED`, `FAILED`, `CANCELLED`) back into the list and
 *   architecture caches without requiring SSE (P2-03).
 * - Displays complete `report.context` audit (included files, redactions, excluded paths with
 *   reasons) so users can verify everything sent to or held back from the model (P3-01).
 */
export function ProjectAnalysesSection({ projectId }: { projectId: string }) {
  const analysesQuery = useProjectAnalyses(projectId);
  const startMutation = useStartProjectAnalysis(projectId);
  const cancelMutation = useCancelProjectAnalysis(projectId);

  const [modelInput, setModelInput] = useState('');
  const [selectedAnalysisId, setSelectedAnalysisId] = useState<string | null>(null);
  const [conflictNotice, setConflictNotice] = useState<string | null>(null);
  const activeProjectRef = useRef(projectId);
  activeProjectRef.current = projectId;

  const rawAnalyses = useMemo(() => analysesQuery.data?.data ?? [], [analysesQuery.data?.data]);
  const listActiveRun = rawAnalyses.find((a) => isActiveAnalysisState(a.state)) ?? null;

  useEffect(() => {
    setSelectedAnalysisId(null);
    setConflictNotice(null);
    setModelInput('');
    startMutation.reset();
    cancelMutation.reset();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [projectId]);

  const effectiveAnalysisId = selectedAnalysisId ?? listActiveRun?.id ?? rawAnalyses[0]?.id ?? null;
  const selectedListRun = rawAnalyses.find((a) => a.id === effectiveAnalysisId) ?? null;
  const detailQuery = useProjectAnalysis(projectId, effectiveAnalysisId, {
    knownState: selectedListRun?.state ?? null,
    isBackground: false,
  });

  // Keep polling any active run even when the user inspects a historical analysis (P2-03 §6.3 + P2-04).
  const backgroundActiveId =
    listActiveRun && listActiveRun.id !== effectiveAnalysisId ? listActiveRun.id : null;
  const backgroundActiveQuery = useProjectAnalysis(projectId, backgroundActiveId, {
    knownState: listActiveRun?.state ?? null,
    isBackground: true,
  });

  const detailData =
    detailQuery.data?.data &&
    detailQuery.data.data.projectId === projectId &&
    detailQuery.data.data.id === effectiveAnalysisId
      ? detailQuery.data.data
      : null;

  const backgroundActiveData =
    backgroundActiveQuery.data?.data &&
    backgroundActiveQuery.data.data.projectId === projectId &&
    backgroundActiveQuery.data.data.id === backgroundActiveId
      ? backgroundActiveQuery.data.data
      : null;

  const analyses = useMemo(() => {
    const liveById = new Map<string, typeof detailData>();
    if (detailData) {
      liveById.set(detailData.id, detailData);
    }
    if (backgroundActiveData) {
      liveById.set(backgroundActiveData.id, backgroundActiveData);
    }
    if (liveById.size === 0) {
      return rawAnalyses;
    }
    return rawAnalyses.map((item) => reconcileAnalysisListItem(item, liveById.get(item.id)));
  }, [backgroundActiveData, detailData, rawAnalyses]);

  const activeRun = analyses.find((a) => isActiveAnalysisState(a.state)) ?? null;
  const selectedAnalysis = detailData;

  const isUnsupportedEndpoint =
    analysesQuery.isError &&
    isApiError(analysesQuery.error) &&
    (analysesQuery.error.kind === 'NOT_FOUND' || analysesQuery.error.status === 405);

  async function handleStartAnalysis(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const capturedProjectId = projectId;
    setConflictNotice(null);
    startMutation.reset();
    try {
      const trimmedModel = modelInput.trim();
      const created = await startMutation.mutateAsync(
        trimmedModel ? { model: trimmedModel } : undefined,
      );
      if (activeProjectRef.current === capturedProjectId) {
        setSelectedAnalysisId(created.data.id);
      }
    } catch (error) {
      if (activeProjectRef.current !== capturedProjectId) {
        return;
      }
      if (isApiError(error) && error.kind === 'CONFLICT' && error.code === 'INVALID_STATE') {
        const refreshed = await analysesQuery.refetch();
        if (activeProjectRef.current !== capturedProjectId) {
          return;
        }
        const running = refreshed.data?.data.find((a) => isActiveAnalysisState(a.state));
        if (running) {
          setSelectedAnalysisId(running.id);
        }
        setConflictNotice(
          'An AI analysis is already in progress for this project. Showing the active run below.',
        );
      }
    }
  }

  return (
    <Panel
      title="AI Architectural Analyses (0.7.0-draft)"
      subtitle="Server-managed AI analyses with progress tracking, cancellation, and full redaction/context audit"
      action={<Cpu aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
    >
      <div className="space-y-4">
        {isUnsupportedEndpoint ? (
          <EmptyState
            title="AI Analyses endpoint unavailable on this Backend version"
            description="Starting and tracking AI analyses from the GUI (POST /api/v1/projects/{projectId}/analyses) requires DocGen API 0.7.0-draft (phase B7.3)."
          />
        ) : (
          <>
            <form
              onSubmit={(e) => void handleStartAnalysis(e)}
              className="flex flex-wrap items-end gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3"
            >
              <div className="min-w-[200px] flex-1">
                <label
                  htmlFor="analysis-model-input"
                  className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
                >
                  Model (optional — defaults to configured Backend model)
                </label>
                <Input
                  id="analysis-model-input"
                  value={modelInput}
                  onChange={(e) => setModelInput(e.target.value)}
                  placeholder="e.g. qwen3:8b (leave blank for default)"
                  disabled={startMutation.isPending}
                />
              </div>
              <Button
                type="submit"
                size="md"
                variant="primary"
                disabled={startMutation.isPending || Boolean(activeRun)}
              >
                <Play aria-hidden="true" className="h-3.5 w-3.5" />
                {startMutation.isPending
                  ? 'Starting…'
                  : activeRun
                    ? 'Analysis Running…'
                    : 'Run AI Analysis'}
              </Button>
            </form>

            {conflictNotice && (
              <div
                role="status"
                className="rounded-[var(--dg-radius-md)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/35 p-3 text-[12px] text-[var(--dg-text-primary)]"
              >
                {conflictNotice}
              </div>
            )}

            {startMutation.isError && !conflictNotice && (
              <ErrorState title="Could not start AI analysis" error={startMutation.error} />
            )}

            {cancelMutation.isError && (
              <ErrorState title="Could not cancel AI analysis" error={cancelMutation.error} />
            )}

            {/* Background active analysis tracking interruption indicator (P2-04 §4.6) */}
            {backgroundActiveId && backgroundActiveQuery.trackingStatus.kind !== 'ok' && (
              <div
                role="status"
                aria-live="polite"
                className="flex flex-wrap items-center justify-between gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/35 p-3 text-[12px] text-[var(--dg-text-primary)]"
              >
                <div className="flex items-start gap-2">
                  <WifiOff
                    aria-hidden="true"
                    className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-warning)]"
                  />
                  <div>
                    {backgroundActiveQuery.trackingStatus.kind === 'transient_error' ? (
                      <>
                        <p className="font-medium">
                          Background status updates temporarily interrupted for active run{' '}
                          <span className="font-mono">{backgroundActiveId}</span>
                        </p>
                        <p className="text-[11px] text-[var(--dg-text-secondary)]">
                          The analysis may still be running on the backend (communication issue,
                          not a confirmed analysis failure). Reconnecting automatically{' '}
                          {formatRetrySeconds(backgroundActiveQuery.trackingStatus.nextRetryMs)}…
                        </p>
                      </>
                    ) : (
                      <>
                        <p className="font-medium">
                          Background status tracking paused for active run{' '}
                          <span className="font-mono">{backgroundActiveId}</span>
                        </p>
                        <p className="text-[11px] text-[var(--dg-text-secondary)]">
                          Automatic polling stopped after a non-retryable error. Your selected
                          historical report remains unaffected.
                        </p>
                      </>
                    )}
                  </div>
                </div>
                <Button
                  type="button"
                  size="sm"
                  variant="secondary"
                  disabled={backgroundActiveQuery.isFetching}
                  onClick={() => {
                    void backgroundActiveQuery.retryTracking();
                    void analysesQuery.refetch();
                  }}
                >
                  <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                  Retry status check
                </Button>
              </div>
            )}

            {analysesQuery.isPending ? (
              <LoadingState label="Loading project AI analyses…" />
            ) : analysesQuery.isError ? (
              <ErrorState
                title="Could not load project AI analyses"
                error={analysesQuery.error}
                onRetry={() => void analysesQuery.refetch()}
              />
            ) : analyses.length === 0 ? (
              <EmptyState
                title="No AI analyses recorded yet"
                description="Run an AI analysis above to generate a narrative architecture report and inspect the exact context sent to the model."
              />
            ) : (
              <div className="grid grid-cols-1 gap-4 xl:grid-cols-3">
                {/* Recent analyses selector */}
                <div className="space-y-2">
                  <p className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                    Recent Runs ({analyses.length})
                  </p>
                  <ul className="space-y-1.5" aria-label="Project AI analysis runs">
                    {analyses.map((run) => {
                      const isSelected = run.id === effectiveAnalysisId;
                      return (
                        <li key={run.id}>
                          <button
                            type="button"
                            onClick={() => setSelectedAnalysisId(run.id)}
                            className={`w-full rounded-[var(--dg-radius-md)] border p-2.5 text-left text-[12px] transition-colors ${
                              isSelected
                                ? 'border-[var(--dg-accent)] bg-[var(--dg-bg-subtle)]'
                                : 'border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] hover:border-[var(--dg-border-strong)]'
                            }`}
                          >
                            <div className="flex items-center justify-between gap-2">
                              <Badge tone={analysisStateTone(run.state)} mono>
                                {run.state}
                              </Badge>
                              <span className="font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
                                {formatShortTimestamp(run.createdAt)}
                              </span>
                            </div>
                            <p className="mt-1 truncate font-mono text-[11px] text-[var(--dg-text-secondary)]">
                              model: {run.model}
                            </p>
                          </button>
                        </li>
                      );
                    })}
                  </ul>
                </div>

                {/* Selected analysis detail & report */}
                <div className="xl:col-span-2">
                  {detailQuery.isPending && !selectedAnalysis ? (
                    <LoadingState label="Loading analysis details…" />
                  ) : !selectedAnalysis && detailQuery.isError ? (
                    detailQuery.trackingStatus.kind === 'transient_error' &&
                    isActiveAnalysisState(selectedListRun?.state) ? (
                      <div
                        role="status"
                        className="space-y-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/35 p-4 text-[12px]"
                      >
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <p className="flex items-center gap-1.5 font-semibold text-[var(--dg-text-primary)]">
                            <WifiOff
                              aria-hidden="true"
                              className="h-4 w-4 text-[var(--dg-warning)]"
                            />
                            Communication temporarily unavailable — reconnecting automatically{' '}
                            {formatRetrySeconds(detailQuery.trackingStatus.nextRetryMs)}
                          </p>
                          <Button
                            type="button"
                            size="sm"
                            variant="secondary"
                            disabled={detailQuery.isFetching}
                            onClick={() => void detailQuery.retryTracking()}
                          >
                            <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                            Retry now
                          </Button>
                        </div>
                        <p className="text-[var(--dg-text-secondary)]">
                          Last known status from list:{' '}
                          <span className="font-mono">{selectedListRun?.state}</span>. A temporary
                          connection problem does not mean the analysis failed on the backend.
                        </p>
                      </div>
                    ) : (
                      <ErrorState
                        title="Could not load analysis details"
                        error={detailQuery.error}
                        onRetry={() => void detailQuery.retryTracking()}
                      />
                    )
                  ) : !selectedAnalysis ? null : (
                    <div className="space-y-3 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-4 text-[12px]">
                      {/* Non-destructive live tracking status indicator preserving last known valid state */}
                      {detailQuery.trackingStatus.kind === 'transient_error' && (
                        <div
                          role="status"
                          aria-live="polite"
                          className="flex flex-wrap items-center justify-between gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/35 p-2.5 text-[12px]"
                        >
                          <div className="flex items-start gap-2">
                            <WifiOff
                              aria-hidden="true"
                              className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--dg-warning)]"
                            />
                            <div>
                              <p className="font-medium text-[var(--dg-text-primary)]">
                                Live updates temporarily unavailable — showing last known state (
                                {selectedAnalysis.state})
                              </p>
                              <p className="text-[11px] text-[var(--dg-text-secondary)]">
                                Reconnecting automatically{' '}
                                {formatRetrySeconds(detailQuery.trackingStatus.nextRetryMs)} (attempt{' '}
                                {detailQuery.trackingStatus.consecutiveFailures}). Communication
                                errors do not indicate that the analysis failed.
                              </p>
                            </div>
                          </div>
                          <Button
                            type="button"
                            size="sm"
                            variant="secondary"
                            disabled={detailQuery.isFetching}
                            onClick={() => void detailQuery.retryTracking()}
                          >
                            <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                            Retry now
                          </Button>
                        </div>
                      )}

                      {detailQuery.trackingStatus.kind === 'definitive_error' && (
                        <div
                          role="alert"
                          className="flex flex-wrap items-center justify-between gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]/35 p-2.5 text-[12px]"
                        >
                          <div>
                            <p className="font-medium text-[var(--dg-text-primary)]">
                              Automatic status polling stopped — unable to refresh analysis
                            </p>
                            <p className="text-[11px] text-[var(--dg-text-secondary)]">
                              {detailQuery.trackingStatus.error instanceof Error
                                ? detailQuery.trackingStatus.error.message
                                : 'Non-retryable tracking error.'}{' '}
                              Showing the last known state ({selectedAnalysis.state}).
                            </p>
                          </div>
                          <Button
                            type="button"
                            size="sm"
                            variant="secondary"
                            disabled={detailQuery.isFetching}
                            onClick={() => void detailQuery.retryTracking()}
                          >
                            <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                            Retry tracking
                          </Button>
                        </div>
                      )}

                      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--dg-border-subtle)] pb-3">
                        <div className="flex flex-wrap items-center gap-2">
                          <Badge tone={analysisStateTone(selectedAnalysis.state)} mono>
                            {selectedAnalysis.state}
                          </Badge>
                          <Badge tone="neutral" mono>
                            model: {selectedAnalysis.model}
                          </Badge>
                          <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">
                            {selectedAnalysis.id}
                          </span>
                        </div>
                        {(selectedAnalysis.state === 'PENDING' ||
                          selectedAnalysis.state === 'RUNNING') && (
                          <Button
                            size="sm"
                            variant="danger"
                            disabled={cancelMutation.isPending}
                            onClick={() => void cancelMutation.mutateAsync(selectedAnalysis.id)}
                          >
                            <Ban aria-hidden="true" className="h-3.5 w-3.5" />
                            Cancel Analysis
                          </Button>
                        )}
                      </div>

                      {(selectedAnalysis.state === 'PENDING' ||
                        selectedAnalysis.state === 'RUNNING') && (
                        <div className="space-y-1.5">
                          <p className="text-[var(--dg-text-primary)]">
                            {selectedAnalysis.progress
                              ? `Stage: ${formatAnalysisStage(selectedAnalysis.progress.stage)}${
                                  selectedAnalysis.progress.percent !== null
                                    ? ` (${Math.round(selectedAnalysis.progress.percent)}%)`
                                    : ''
                                }`
                              : selectedAnalysis.state === 'PENDING'
                                ? 'Queued — waiting for local model turn…'
                                : 'Running analysis…'}
                          </p>
                          {selectedAnalysis.progress?.percent !== null &&
                            selectedAnalysis.progress?.percent !== undefined && (
                              <div
                                role="progressbar"
                                aria-label="AI analysis progress"
                                aria-valuenow={Math.round(selectedAnalysis.progress.percent)}
                                aria-valuemin={0}
                                aria-valuemax={100}
                                className="h-1.5 w-full overflow-hidden rounded-full bg-[var(--dg-bg-subtle)]"
                              >
                                <div
                                  className="h-full bg-[var(--dg-accent)] transition-all"
                                  style={{
                                    width: `${Math.min(100, Math.max(0, selectedAnalysis.progress.percent))}%`,
                                  }}
                                />
                              </div>
                            )}
                        </div>
                      )}

                      {selectedAnalysis.state === 'FAILED' && selectedAnalysis.failure && (
                        <div
                          role="alert"
                          className="rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]/40 p-3"
                        >
                          <p className="flex items-center gap-1.5 font-semibold text-[var(--dg-text-primary)]">
                            <AlertCircle aria-hidden="true" className="h-4 w-4 text-[var(--dg-danger)]" />
                            Analysis failed ({selectedAnalysis.failure.code})
                          </p>
                          <p className="mt-1 whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
                            {selectedAnalysis.failure.message}
                          </p>
                          {failureGuidance(selectedAnalysis.failure.code) && (
                            <p className="mt-1.5 text-[11px] text-[var(--dg-text-muted)]">
                              {failureGuidance(selectedAnalysis.failure.code)}
                            </p>
                          )}
                        </div>
                      )}

                      {selectedAnalysis.state === 'CANCELLED' && (
                        <div
                          role="status"
                          className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-3 text-[var(--dg-text-secondary)]"
                        >
                          This analysis was cancelled before completion. You can start a new
                          analysis above.
                        </div>
                      )}

                      {selectedAnalysis.report && (
                        <div className="space-y-3">
                          <div className="space-y-1.5">
                            <p className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                              <CheckCircle2 aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-success)]" />
                              Model Narrative (untrusted text · prompt v{selectedAnalysis.report.promptVersion})
                            </p>
                            <p className="whitespace-pre-wrap break-words text-[var(--dg-text-primary)]">
                              {selectedAnalysis.report.narrative.summary}
                            </p>
                            <p className="whitespace-pre-wrap break-words text-[var(--dg-text-secondary)]">
                              {selectedAnalysis.report.narrative.architecture}
                            </p>
                          </div>

                          {/* Context & Redaction Audit (`report.context`, docs/api/frontend-integration.md §9, P3-01) */}
                          <AnalysisPrivacyAudit
                            analysisId={selectedAnalysis.id}
                            context={selectedAnalysis.report.context}
                          />
                        </div>
                      )}
                    </div>
                  )}
                </div>
              </div>
            )}
          </>
        )}
      </div>
    </Panel>
  );
}
