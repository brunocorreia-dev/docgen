import { describe, expect, it } from 'vitest';
import { ZodError } from 'zod';
import { ApiError } from '@/services/api/errors';
import type { ProjectAnalysis } from '@/types/domain';
import {
  ANALYSIS_POLL_MAX_BACKOFF_MS,
  ANALYSIS_POLL_MAX_RETRY_AFTER_MS,
  ANALYSIS_POLL_NORMAL_MS,
  classifyAnalysisPollingError,
  computeAnalysisPollIntervalMs,
  computeTransientBackoffMs,
  reconcileAnalysisListItem,
} from './analysisPolling';

function makeAnalysis(overrides: Partial<ProjectAnalysis> = {}): ProjectAnalysis {
  return {
    id: 'an-1',
    projectId: 'proj-1',
    model: 'qwen3:8b',
    state: 'RUNNING',
    progress: { stage: 'generating', percent: 50 },
    report: null,
    failure: null,
    createdAt: '2026-12-24T12:00:00Z',
    startedAt: '2026-12-24T12:00:01Z',
    finishedAt: null,
    ...overrides,
  };
}

describe('analysisPolling (P2-04 error classification, backoff, and monotonic reconciliation)', () => {
  it('classifies transient network/timeout/408/429/502/503/504 errors separately from definitive 400/401/403/404/schema errors and intentional aborts', () => {
    // Transient errors
    expect(
      classifyAnalysisPollingError(
        new ApiError({ kind: 'BACKEND_UNAVAILABLE', code: 'TIMEOUT', message: 'Timeout' }),
      ),
    ).toBe('transient');
    expect(
      classifyAnalysisPollingError(new ApiError({ kind: 'OFFLINE', message: 'Offline' })),
    ).toBe('transient');
    expect(
      classifyAnalysisPollingError(
        new ApiError({ kind: 'BACKEND_UNAVAILABLE', status: 408, message: 'Request Timeout' }),
      ),
    ).toBe('transient');
    expect(
      classifyAnalysisPollingError(
        new ApiError({ kind: 'RATE_LIMITED', status: 429, message: 'Too Many Requests' }),
      ),
    ).toBe('transient');
    expect(
      classifyAnalysisPollingError(
        new ApiError({ kind: 'SERVER_ERROR', status: 502, message: 'Bad Gateway' }),
      ),
    ).toBe('transient');
    expect(
      classifyAnalysisPollingError(
        new ApiError({ kind: 'DEPENDENCY_UNAVAILABLE', status: 503, message: 'Unavailable' }),
      ),
    ).toBe('transient');
    expect(
      classifyAnalysisPollingError(
        new ApiError({ kind: 'SERVER_ERROR', status: 504, message: 'Gateway Timeout' }),
      ),
    ).toBe('transient');
    expect(classifyAnalysisPollingError(new TypeError('Failed to fetch'))).toBe('transient');

    // Definitive errors
    for (const status of [400, 401, 403, 404, 405, 422]) {
      expect(
        classifyAnalysisPollingError(
          new ApiError({ kind: 'UNKNOWN', status, message: `HTTP ${status}`, retryable: false }),
        ),
      ).toBe('definitive');
    }
    expect(
      classifyAnalysisPollingError(
        new ApiError({
          kind: 'CONTRACT_MISMATCH',
          status: 200,
          message: 'Schema mismatch',
          retryable: false,
        }),
      ),
    ).toBe('definitive');
    expect(classifyAnalysisPollingError(new ZodError([]))).toBe('definitive');

    // Intentional abort (B08)
    const abortErr = new DOMException('The operation was aborted.', 'AbortError');
    expect(classifyAnalysisPollingError(abortErr)).toBe('aborted');
    const namedAbort = new Error('aborted');
    namedAbort.name = 'AbortError';
    expect(classifyAnalysisPollingError(namedAbort)).toBe('aborted');
  });

  it('applies progressive backoff (1.5s -> 3s -> 6s -> 12s -> 30s cap) and respects Retry-After bounds (B01/B09)', () => {
    const err503 = new ApiError({ kind: 'DEPENDENCY_UNAVAILABLE', status: 503, message: '503' });
    expect(computeTransientBackoffMs(1, err503)).toBe(1_500);
    expect(computeTransientBackoffMs(2, err503)).toBe(3_000);
    expect(computeTransientBackoffMs(3, err503)).toBe(6_000);
    expect(computeTransientBackoffMs(4, err503)).toBe(12_000);
    expect(computeTransientBackoffMs(5, err503)).toBe(ANALYSIS_POLL_MAX_BACKOFF_MS);
    expect(computeTransientBackoffMs(9, err503)).toBe(ANALYSIS_POLL_MAX_BACKOFF_MS);

    // Retry-After larger than current backoff is honored
    const err429WithRetryAfter = new ApiError({
      kind: 'RATE_LIMITED',
      status: 429,
      message: 'Rate limited',
      retryAfterMs: 5_000,
    });
    expect(computeTransientBackoffMs(1, err429WithRetryAfter)).toBe(5_000);
    // Retry-After smaller than progressive backoff never undercuts backoff
    expect(computeTransientBackoffMs(3, err429WithRetryAfter)).toBe(6_000);
    // Retry-After of 0 never tight-loops below normal poll interval
    const err429Zero = new ApiError({
      kind: 'RATE_LIMITED',
      status: 429,
      message: 'Rate limited',
      retryAfterMs: 0,
    });
    expect(computeTransientBackoffMs(1, err429Zero)).toBe(ANALYSIS_POLL_NORMAL_MS);
    // Huge Retry-After is safely capped
    const err429Huge = new ApiError({
      kind: 'RATE_LIMITED',
      status: 429,
      message: 'Rate limited',
      retryAfterMs: 300_000,
    });
    expect(computeTransientBackoffMs(1, err429Huge)).toBe(ANALYSIS_POLL_MAX_RETRY_AFTER_MS);
  });

  it('computes poll intervals cleanly for active, transient-error, definitive-error, terminal, and background cases', () => {
    // Healthy active run polls at 1.5s
    expect(
      computeAnalysisPollIntervalMs({
        projectMatches: true,
        detailState: 'RUNNING',
        listKnownState: 'RUNNING',
        queryStatus: 'success',
        error: null,
        consecutiveTransientFailures: 0,
      }),
    ).toBe(ANALYSIS_POLL_NORMAL_MS);

    // Transient error on known-active run (even before detail loaded!) continues with backoff
    expect(
      computeAnalysisPollIntervalMs({
        projectMatches: true,
        detailState: undefined,
        listKnownState: 'PENDING',
        queryStatus: 'error',
        error: new ApiError({ kind: 'DEPENDENCY_UNAVAILABLE', status: 503, message: '503' }),
        consecutiveTransientFailures: 2,
      }),
    ).toBe(3_000);

    // Definitive 404 or 401 stops polling immediately
    expect(
      computeAnalysisPollIntervalMs({
        projectMatches: true,
        detailState: 'RUNNING',
        listKnownState: 'RUNNING',
        queryStatus: 'error',
        error: new ApiError({ kind: 'NOT_FOUND', status: 404, message: 'Not found' }),
        consecutiveTransientFailures: 1,
      }),
    ).toBe(false);

    // Terminal detail stops polling immediately
    for (const terminal of ['SUCCEEDED', 'FAILED', 'CANCELLED'] as const) {
      expect(
        computeAnalysisPollIntervalMs({
          projectMatches: true,
          detailState: terminal,
          listKnownState: 'RUNNING',
          queryStatus: 'success',
          error: null,
          consecutiveTransientFailures: 0,
        }),
      ).toBe(false);
    }

    // Background tracker stops as soon as list confirms terminal state
    expect(
      computeAnalysisPollIntervalMs({
        projectMatches: true,
        detailState: 'RUNNING',
        listKnownState: 'SUCCEEDED',
        queryStatus: 'error',
        error: new ApiError({ kind: 'DEPENDENCY_UNAVAILABLE', status: 503, message: '503' }),
        consecutiveTransientFailures: 1,
        isBackground: true,
      }),
    ).toBe(false);

    // Project mismatch stops polling immediately
    expect(
      computeAnalysisPollIntervalMs({
        projectMatches: false,
        detailState: 'RUNNING',
        listKnownState: 'RUNNING',
        queryStatus: 'success',
        error: null,
        consecutiveTransientFailures: 0,
      }),
    ).toBe(false);
  });

  it('reconciles list items monotonically without downgrading terminal list states or leaking report payloads (C09/D07)', () => {
    const listSucceeded = makeAnalysis({ state: 'SUCCEEDED', progress: null, report: null });
    const staleRunningDetail = makeAnalysis({ state: 'RUNNING', progress: { stage: 'generating', percent: 70 } });

    // Stale RUNNING detail MUST NOT overwrite newer SUCCEEDED list state
    expect(reconcileAnalysisListItem(listSucceeded, staleRunningDetail)).toBe(listSucceeded);

    // Stale PENDING detail MUST NOT downgrade RUNNING list state
    const listRunning = makeAnalysis({ state: 'RUNNING' });
    const stalePendingDetail = makeAnalysis({ state: 'PENDING', progress: null });
    expect(reconcileAnalysisListItem(listRunning, stalePendingDetail)).toBe(listRunning);

    // Valid forward transition to SUCCEEDED updates state while strictly keeping report: null
    const freshSucceededDetail = makeAnalysis({
      state: 'SUCCEEDED',
      progress: null,
      finishedAt: '2026-12-24T12:05:00Z',
      report: {
        id: 'rep-1',
        projectId: 'proj-1',
        operationId: 'op-1',
        createdAt: '2026-12-24T12:05:00Z',
        model: 'qwen3:8b',
        promptVersion: '2',
        narrative: { summary: 'Ok', architecture: 'Ok', components: [], observations: [] },
        facts: { languages: [], manifests: [], technologies: [] },
        analyzedFiles: [],
        chunks: 1,
        context: { included: [], excluded: [], bytes: 0, truncated: false, redactions: 0 },
      },
    });
    const reconciled = reconcileAnalysisListItem(listRunning, freshSucceededDetail);
    expect(reconciled.state).toBe('SUCCEEDED');
    expect(reconciled.report).toBeNull();

    // Cross-project detail is ignored
    const otherProjectDetail = makeAnalysis({ projectId: 'proj-other', state: 'FAILED' });
    expect(reconcileAnalysisListItem(listRunning, otherProjectDetail)).toBe(listRunning);
  });
});
