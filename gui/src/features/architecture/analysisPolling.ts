import { isApiError } from '@/services/api/errors';
import type { AnalysisState, ProjectAnalysis } from '@/types/domain';

export const ANALYSIS_POLL_NORMAL_MS = 1_500;
export const ANALYSIS_POLL_BACKOFF_SCHEDULE_MS = [1_500, 3_000, 6_000, 12_000, 30_000] as const;
export const ANALYSIS_POLL_MAX_BACKOFF_MS = 30_000;
export const ANALYSIS_POLL_MAX_RETRY_AFTER_MS = 60_000;

export type AnalysisPollingErrorCategory = 'aborted' | 'transient' | 'definitive';

export interface AnalysisTrackingStatus {
  kind: 'ok' | 'transient_error' | 'definitive_error';
  consecutiveFailures: number;
  nextRetryMs: number | null;
  error: unknown;
}

export const INITIAL_ANALYSIS_TRACKING_STATUS: AnalysisTrackingStatus = {
  kind: 'ok',
  consecutiveFailures: 0,
  nextRetryMs: null,
  error: null,
};

export function isActiveAnalysisState(state: AnalysisState | null | undefined): boolean {
  return state === 'PENDING' || state === 'RUNNING';
}

export function isTerminalAnalysisState(state: AnalysisState | null | undefined): boolean {
  return state === 'SUCCEEDED' || state === 'FAILED' || state === 'CANCELLED';
}

export function toListAnalysisItem(analysis: ProjectAnalysis): ProjectAnalysis {
  // Preserve OpenAPI 0.7.0-draft list item contract (`report` is always null in list responses).
  return {
    ...analysis,
    report: null,
  };
}

/**
 * Monotonically merges a detail snapshot into a list item without ever downgrading a
 * newer terminal state (`SUCCEEDED`/`FAILED`/`CANCELLED`) or `RUNNING` state back to an
 * older active state (`PENDING`/`RUNNING`), while preserving `report: null` on list items.
 */
export function reconcileAnalysisListItem(
  listItem: ProjectAnalysis,
  detail: ProjectAnalysis | null | undefined,
): ProjectAnalysis {
  if (!detail || detail.id !== listItem.id || detail.projectId !== listItem.projectId) {
    return listItem;
  }

  // Never overwrite a confirmed terminal list state with an older active detail snapshot.
  if (isTerminalAnalysisState(listItem.state) && isActiveAnalysisState(detail.state)) {
    return listItem;
  }

  // Never downgrade RUNNING back to PENDING.
  if (listItem.state === 'RUNNING' && detail.state === 'PENDING') {
    return listItem;
  }

  if (
    detail.state === listItem.state &&
    detail.progress?.stage === listItem.progress?.stage &&
    detail.progress?.percent === listItem.progress?.percent &&
    detail.finishedAt === listItem.finishedAt &&
    detail.failure?.code === listItem.failure?.code
  ) {
    return listItem;
  }

  return toListAnalysisItem({
    ...listItem,
    state: detail.state,
    progress: detail.progress,
    failure: detail.failure,
    startedAt: detail.startedAt,
    finishedAt: detail.finishedAt,
  });
}

/**
 * Classifies polling errors into:
 * - `'aborted'`: intentional cancellation via `AbortSignal` (never treated as outage).
 * - `'transient'`: network/offline/timeout/408/429/502/503/504/retryable failures that
 *   should recover automatically with bounded exponential backoff.
 * - `'definitive'`: 400/401/403/404/405/422, contract/schema mismatch, or non-retryable
 *   errors that must immediately stop automatic polling.
 */
export function classifyAnalysisPollingError(error: unknown): AnalysisPollingErrorCategory {
  if (
    (typeof DOMException !== 'undefined' && error instanceof DOMException && error.name === 'AbortError') ||
    (error instanceof Error && error.name === 'AbortError') ||
    (typeof error === 'object' &&
      error !== null &&
      'name' in error &&
      (error as { name?: unknown }).name === 'AbortError')
  ) {
    return 'aborted';
  }

  if (isApiError(error)) {
    if (
      error.status === 400 ||
      error.status === 401 ||
      error.status === 403 ||
      error.status === 404 ||
      error.status === 405 ||
      error.status === 422
    ) {
      return 'definitive';
    }

    if (
      error.kind === 'UNAUTHORIZED' ||
      error.kind === 'PERMISSION_DENIED' ||
      error.kind === 'NOT_FOUND' ||
      error.kind === 'VALIDATION_ERROR' ||
      error.kind === 'CONTRACT_MISMATCH' ||
      error.kind === 'CONFLICT'
    ) {
      return 'definitive';
    }

    if (
      error.status === 408 ||
      error.status === 429 ||
      error.status === 502 ||
      error.status === 503 ||
      error.status === 504
    ) {
      return 'transient';
    }

    if (
      error.kind === 'BACKEND_UNAVAILABLE' ||
      error.kind === 'OFFLINE' ||
      error.kind === 'RATE_LIMITED' ||
      error.kind === 'DEPENDENCY_UNAVAILABLE' ||
      error.kind === 'SERVER_ERROR'
    ) {
      return 'transient';
    }

    return error.retryable ? 'transient' : 'definitive';
  }

  if (error instanceof Error && error.name === 'ZodError') {
    return 'definitive';
  }

  if (error instanceof TypeError) {
    return 'transient';
  }

  if (error instanceof Error && /timeout|network|failed to fetch|econnrefused/i.test(error.message)) {
    return 'transient';
  }

  return 'definitive';
}

/**
 * Computes bounded progressive backoff (`1.5s -> 3s -> 6s -> 12s -> 30s`) while honoring
 * `Retry-After` when provided by HTTP 429/503 responses.
 */
export function computeTransientBackoffMs(consecutiveFailures: number, error: unknown): number {
  const clampedIndex = Math.min(
    Math.max(consecutiveFailures, 1) - 1,
    ANALYSIS_POLL_BACKOFF_SCHEDULE_MS.length - 1,
  );
  const scheduledMs = ANALYSIS_POLL_BACKOFF_SCHEDULE_MS[clampedIndex]!;

  if (isApiError(error) && typeof error.retryAfterMs === 'number' && Number.isFinite(error.retryAfterMs)) {
    return Math.min(
      Math.max(scheduledMs, error.retryAfterMs, ANALYSIS_POLL_NORMAL_MS),
      ANALYSIS_POLL_MAX_RETRY_AFTER_MS,
    );
  }

  return Math.min(scheduledMs, ANALYSIS_POLL_MAX_BACKOFF_MS);
}

export interface ComputePollIntervalParams {
  projectMatches: boolean;
  detailState: AnalysisState | null | undefined;
  listKnownState: AnalysisState | null | undefined;
  queryStatus: 'pending' | 'error' | 'success';
  error: unknown;
  consecutiveTransientFailures: number;
  isBackground?: boolean;
}

/**
 * Determines the next polling interval (`ms`) or `false` to stop polling.
 *
 * Guarantees:
 * - Normal active polling runs every `1500ms`.
 * - Terminal states (`SUCCEEDED`, `FAILED`, `CANCELLED`) always stop polling.
 * - Background trackers stop immediately once the list already confirms a terminal state.
 * - Transient failures on active analyses continue recovering with bounded progressive backoff.
 * - Definitive errors and intentional aborts immediately terminate automatic polling.
 */
export function computeAnalysisPollIntervalMs(params: ComputePollIntervalParams): number | false {
  const {
    projectMatches,
    detailState,
    listKnownState,
    queryStatus,
    error,
    consecutiveTransientFailures,
    isBackground = false,
  } = params;

  if (!projectMatches) {
    return false;
  }

  if (isTerminalAnalysisState(detailState)) {
    return false;
  }

  if (isTerminalAnalysisState(listKnownState) && isBackground) {
    return false;
  }

  const knownActive =
    isActiveAnalysisState(detailState) || isActiveAnalysisState(listKnownState);
  if (!knownActive) {
    return false;
  }

  if (queryStatus === 'error') {
    const category = classifyAnalysisPollingError(error);
    if (category !== 'transient') {
      return false;
    }
    return computeTransientBackoffMs(consecutiveTransientFailures, error);
  }

  return ANALYSIS_POLL_NORMAL_MS;
}
