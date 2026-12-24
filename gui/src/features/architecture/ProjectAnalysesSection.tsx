import { AlertCircle, Ban, CheckCircle2, Cpu, Play, ShieldCheck } from 'lucide-react';
import { useEffect, useState, type FormEvent } from 'react';
import { EmptyState, ErrorState, LoadingState } from '@/components/feedback/StateViews';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import {
  useCancelProjectAnalysis,
  useProjectAnalyses,
  useProjectAnalysis,
  useStartProjectAnalysis,
} from '@/hooks/useArchitecture';
import { formatBytes, formatShortTimestamp } from '@/lib/format';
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
 * - Polls active analyses (`GET .../analyses/{id}`) and supports cancellation (`POST .../cancel`).
 * - Displays `report.context` (included files, redactions, excluded paths with reasons) so users
 *   can verify no sensitive files were sent to the model.
 */
export function ProjectAnalysesSection({ projectId }: { projectId: string }) {
  const analysesQuery = useProjectAnalyses(projectId);
  const startMutation = useStartProjectAnalysis(projectId);
  const cancelMutation = useCancelProjectAnalysis(projectId);

  const [modelInput, setModelInput] = useState('');
  const [selectedAnalysisId, setSelectedAnalysisId] = useState<string | null>(null);
  const [conflictNotice, setConflictNotice] = useState<string | null>(null);

  const analyses = analysesQuery.data?.data ?? [];
  const activeRun = analyses.find((a) => a.state === 'RUNNING' || a.state === 'PENDING') ?? null;

  useEffect(() => {
    setSelectedAnalysisId(null);
    setConflictNotice(null);
    setModelInput('');
  }, [projectId]);

  const effectiveAnalysisId = selectedAnalysisId ?? activeRun?.id ?? analyses[0]?.id ?? null;
  const detailQuery = useProjectAnalysis(projectId, effectiveAnalysisId);
  const selectedAnalysis = detailQuery.data?.data ?? null;

  const isUnsupportedEndpoint =
    analysesQuery.isError &&
    isApiError(analysesQuery.error) &&
    (analysesQuery.error.kind === 'NOT_FOUND' || analysesQuery.error.status === 405);

  async function handleStartAnalysis(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setConflictNotice(null);
    startMutation.reset();
    try {
      const trimmedModel = modelInput.trim();
      const created = await startMutation.mutateAsync(
        trimmedModel ? { model: trimmedModel } : undefined,
      );
      setSelectedAnalysisId(created.data.id);
    } catch (error) {
      if (isApiError(error) && error.kind === 'CONFLICT' && error.code === 'INVALID_STATE') {
        const refreshed = await analysesQuery.refetch();
        const running = refreshed.data?.data.find(
          (a) => a.state === 'RUNNING' || a.state === 'PENDING',
        );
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
                  {detailQuery.isPending ? (
                    <LoadingState label="Loading analysis details…" />
                  ) : detailQuery.isError ? (
                    <ErrorState
                      title="Could not load analysis details"
                      error={detailQuery.error}
                      onRetry={() => void detailQuery.refetch()}
                    />
                  ) : !selectedAnalysis ? null : (
                    <div className="space-y-3 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-4 text-[12px]">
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

                          {/* Context & Redaction Audit (`report.context`, docs/api/frontend-integration.md §9) */}
                          <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-3 space-y-2">
                            <div className="flex flex-wrap items-center justify-between gap-2">
                              <p className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                                <ShieldCheck aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-success)]" />
                                Model Context &amp; Privacy Audit
                              </p>
                              <div className="flex flex-wrap gap-1.5">
                                <Badge tone="neutral" mono>
                                  {selectedAnalysis.report.context.included.length} included
                                </Badge>
                                <Badge tone="neutral" mono>
                                  {selectedAnalysis.report.context.excluded.length} excluded
                                </Badge>
                                <Badge tone="neutral" mono>
                                  {formatBytes(selectedAnalysis.report.context.bytes)}
                                </Badge>
                                <Badge
                                  tone={
                                    selectedAnalysis.report.context.redactions > 0
                                      ? 'warning'
                                      : 'success'
                                  }
                                  mono
                                >
                                  {selectedAnalysis.report.context.redactions} redaction(s)
                                </Badge>
                                {selectedAnalysis.report.context.truncated && (
                                  <Badge tone="warning" mono>
                                    TRUNCATED
                                  </Badge>
                                )}
                              </div>
                            </div>

                            {selectedAnalysis.report.context.excluded.length > 0 && (
                              <div>
                                <p className="text-[11px] text-[var(--dg-text-muted)]">
                                  Held back from model ({selectedAnalysis.report.context.excluded.length}):
                                </p>
                                <ul className="mt-1 flex flex-wrap gap-1.5">
                                  {selectedAnalysis.report.context.excluded.slice(0, 12).map((ex) => (
                                    <li
                                      key={`${ex.reason}-${ex.path}`}
                                      className="rounded border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-1.5 py-0.5 font-mono text-[11px] text-[var(--dg-text-secondary)]"
                                    >
                                      {ex.path} ({ex.reason})
                                    </li>
                                  ))}
                                </ul>
                              </div>
                            )}
                          </div>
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
