import { useCallback, useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  classifyAnalysisPollingError,
  computeAnalysisPollIntervalMs,
  computeTransientBackoffMs,
  INITIAL_ANALYSIS_TRACKING_STATUS,
  isActiveAnalysisState,
  isTerminalAnalysisState,
  reconcileAnalysisListItem,
  toListAnalysisItem,
  type AnalysisTrackingStatus,
} from '@/features/architecture/analysisPolling';
import type { DataEnvelope } from '@/services/api/docgenClient';
import type {
  AnalysisState,
  CodeSnippetSearchParams,
  ProjectAnalysis,
  StartProjectAnalysisInput,
} from '@/types/domain';

export {
  isActiveAnalysisState,
  isTerminalAnalysisState,
  reconcileAnalysisListItem,
  type AnalysisTrackingStatus,
};

export function useProjectArchitecture(projectId: string | null | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['architecture', projectId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getProjectArchitecture(projectId!, signal),
    enabled: Boolean(projectId),
  });
}

/**
 * Explicitly forces map recomputation (`GET /projects/{projectId}/architecture?refresh=true`)
 * per docs/api/frontend-integration.md §9 — reserved for the user's "Recompute Map" button.
 */
export function useRefreshProjectArchitecture(projectId: string | null | undefined) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: () => apiClient.getProjectArchitecture(projectId!, undefined, { refresh: true }),
    onSuccess: (envelope) => {
      queryClient.setQueryData(
        ['architecture', projectId, apiClient.mode, apiClient.baseUrl],
        envelope,
      );
      void queryClient.invalidateQueries({ queryKey: ['architecture-dependencies', projectId] });
    },
  });
}

export function useProjectDependencies(
  projectId: string | null | undefined,
  moduleManifest: string | null | undefined,
) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: [
      'architecture-dependencies',
      projectId,
      moduleManifest ?? null,
      apiClient.mode,
      apiClient.baseUrl,
    ],
    queryFn: ({ signal }) =>
      apiClient.getProjectDependencies(projectId!, moduleManifest ?? undefined, signal),
    enabled: Boolean(projectId && moduleManifest),
  });
}

export function useProjectSnippets(
  projectId: string | null | undefined,
  params: CodeSnippetSearchParams | null,
) {
  const { apiClient } = useWorkspace();
  const trimmedQuery = params?.query.trim() ?? '';

  return useQuery({
    queryKey: [
      'project-snippets',
      projectId,
      trimmedQuery,
      params?.limit ?? 10,
      params?.maxTokens ?? 4000,
      apiClient.mode,
      apiClient.baseUrl,
    ],
    queryFn: ({ signal }) =>
      apiClient.searchProjectSnippets(
        projectId!,
        { query: trimmedQuery, limit: params?.limit, maxTokens: params?.maxTokens },
        signal,
      ),
    enabled: Boolean(projectId && trimmedQuery.length > 0),
  });
}

/**
 * Lists the newest AI analyses for a project (`GET /api/v1/projects/{projectId}/analyses`).
 * Used on mount/reload and SSE reconnect to discover any in-progress or recently completed
 * analysis (§9).
 */
export function useProjectAnalyses(projectId: string | null | undefined) {
  const { apiClient, sseState } = useWorkspace();
  const queryClient = useQueryClient();
  const prevSseStateRef = useRef(sseState);
  const activeRunKeysRef = useRef<Set<string>>(new Set());
  const syncedSucceededKeysRef = useRef<Set<string>>(new Set());

  useEffect(() => {
    const prev = prevSseStateRef.current;
    prevSseStateRef.current = sseState;
    if (
      projectId &&
      sseState === 'connected' &&
      (prev === 'reconnecting' || prev === 'disconnected')
    ) {
      void queryClient.invalidateQueries({
        queryKey: ['project-analyses', projectId, apiClient.mode, apiClient.baseUrl],
      });
    }
  }, [apiClient.baseUrl, apiClient.mode, projectId, queryClient, sseState]);

  const query = useQuery({
    queryKey: ['project-analyses', projectId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.listProjectAnalyses(projectId!, signal),
    enabled: Boolean(projectId),
    retry: false,
  });

  useEffect(() => {
    const runs = query.data?.data;
    if (!projectId || !runs) {
      return;
    }

    let shouldRefreshArchitecture = false;
    for (const run of runs) {
      if (run.projectId !== projectId) {
        continue;
      }
      const key = `${apiClient.mode}|${apiClient.baseUrl}|${projectId}|${run.id}`;
      if (isActiveAnalysisState(run.state)) {
        activeRunKeysRef.current.add(key);
      } else if (
        run.state === 'SUCCEEDED' &&
        activeRunKeysRef.current.has(key) &&
        !syncedSucceededKeysRef.current.has(key)
      ) {
        activeRunKeysRef.current.delete(key);
        syncedSucceededKeysRef.current.add(key);
        shouldRefreshArchitecture = true;
      }
    }

    if (shouldRefreshArchitecture) {
      void queryClient.invalidateQueries({
        queryKey: ['architecture', projectId, apiClient.mode, apiClient.baseUrl],
      });
      void queryClient.invalidateQueries({
        queryKey: ['projects', apiClient.mode, apiClient.baseUrl],
      });
      void queryClient.invalidateQueries({
        queryKey: ['overview', apiClient.mode, apiClient.baseUrl],
      });
    }
  }, [apiClient.baseUrl, apiClient.mode, projectId, query.data, queryClient]);

  return query;
}

export interface UseProjectAnalysisOptions {
  knownState?: AnalysisState | null;
  isBackground?: boolean;
}

/**
 * Fetches one AI analysis with its full report once SUCCEEDED (`GET .../analyses/{analysisId}`).
 * Per docs/api/frontend-integration.md §9, polls every 1.5s while PENDING/RUNNING to display
 * stage/percent progress.
 *
 * P2-03 & P2-04 guarantees:
 * - Disables redundant TanStack Query `retry` so `refetchInterval` is the single scheduling
 *   mechanism with zero overlapping requests.
 * - Survives transient failures (network, timeout, offline, 408/429/502/503/504) using bounded
 *   progressive backoff (`1.5s -> 3s -> 6s -> 12s -> 30s`, honoring `Retry-After`) and resets
 *   to `1.5s` immediately upon recovery or SSE reconnection.
 * - Terminates automatic polling immediately on definitive errors (400/401/403/404/405/422,
 *   schema mismatch), intentional aborts, or terminal states (`SUCCEEDED`/`FAILED`/`CANCELLED`).
 * - Monotonically reconciles list and architecture caches without relying on SSE and without
 *   overwriting fresher terminal list states or violating `report: null` in list items.
 */
export function useProjectAnalysis(
  projectId: string | null | undefined,
  analysisId: string | null | undefined,
  options?: UseProjectAnalysisOptions,
) {
  const { apiClient, sseState } = useWorkspace();
  const queryClient = useQueryClient();
  const observedActiveRef = useRef<Set<string>>(new Set());
  const syncedTerminalRef = useRef<Set<string>>(new Set());
  const consecutiveFailuresRef = useRef(0);
  const mountedRef = useRef(true);
  const prevSseStateRef = useRef(sseState);

  const trackingKey =
    projectId && analysisId
      ? `${apiClient.mode}|${apiClient.baseUrl}|${projectId}|${analysisId}`
      : '';
  const trackingKeyRef = useRef(trackingKey);
  trackingKeyRef.current = trackingKey;

  const knownStateRef = useRef<AnalysisState | null>(options?.knownState ?? null);
  knownStateRef.current = options?.knownState ?? null;

  const [trackingStatus, setTrackingStatus] = useState<AnalysisTrackingStatus>(
    INITIAL_ANALYSIS_TRACKING_STATUS,
  );
  const trackingStatusRef = useRef(trackingStatus);
  trackingStatusRef.current = trackingStatus;

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  // Reset per-analysis failure counters and error status cleanly when project, analysis,
  // or workspace connection changes so old backoff state never leaks into a new context.
  useEffect(() => {
    consecutiveFailuresRef.current = 0;
    setTrackingStatus(INITIAL_ANALYSIS_TRACKING_STATUS);
    if (trackingKey && isActiveAnalysisState(knownStateRef.current)) {
      observedActiveRef.current.add(trackingKey);
    }
  }, [trackingKey]);

  useEffect(() => {
    if (trackingKey && isActiveAnalysisState(options?.knownState)) {
      observedActiveRef.current.add(trackingKey);
    }
  }, [options?.knownState, trackingKey]);

  const query = useQuery({
    queryKey: ['project-analysis', projectId, analysisId, apiClient.mode, apiClient.baseUrl],
    queryFn: async ({ signal }) => {
      const capturedKey = trackingKey;
      try {
        const envelope = await apiClient.getProjectAnalysis(projectId!, analysisId!, signal);
        if (mountedRef.current && trackingKeyRef.current === capturedKey) {
          consecutiveFailuresRef.current = 0;
          setTrackingStatus((prev) =>
            prev.kind === 'ok' ? prev : INITIAL_ANALYSIS_TRACKING_STATUS,
          );
        }
        return envelope;
      } catch (error) {
        const category = classifyAnalysisPollingError(error);
        if (
          mountedRef.current &&
          trackingKeyRef.current === capturedKey &&
          !signal.aborted &&
          category !== 'aborted'
        ) {
          if (category === 'transient') {
            const nextFailures = consecutiveFailuresRef.current + 1;
            consecutiveFailuresRef.current = nextFailures;
            const nextRetryMs = computeTransientBackoffMs(nextFailures, error);
            setTrackingStatus({
              kind: 'transient_error',
              consecutiveFailures: nextFailures,
              nextRetryMs,
              error,
            });
          } else {
            consecutiveFailuresRef.current = 0;
            setTrackingStatus({
              kind: 'definitive_error',
              consecutiveFailures: 0,
              nextRetryMs: null,
              error,
            });
          }
        }
        throw error;
      }
    },
    enabled: Boolean(projectId && analysisId),
    retry: false,
    refetchInterval: (q) => {
      const data = q.state.data?.data;
      const projectMatches = Boolean(projectId && (!data || data.projectId === projectId));
      const cachedList = projectId
        ? queryClient.getQueryData<DataEnvelope<ProjectAnalysis[]>>([
            'project-analyses',
            projectId,
            apiClient.mode,
            apiClient.baseUrl,
          ])
        : undefined;
      const listKnownState =
        cachedList?.data.find((item) => item.id === analysisId)?.state ??
        knownStateRef.current ??
        null;

      return computeAnalysisPollIntervalMs({
        projectMatches,
        detailState: data?.state,
        listKnownState,
        queryStatus: q.state.status,
        error: q.state.error,
        consecutiveTransientFailures: consecutiveFailuresRef.current,
        isBackground: options?.isBackground,
      });
    },
  });

  // Immediately recover from backoff when SSE reconnects so the user does not wait for a long timer.
  useEffect(() => {
    const prev = prevSseStateRef.current;
    prevSseStateRef.current = sseState;
    if (
      projectId &&
      analysisId &&
      sseState === 'connected' &&
      (prev === 'reconnecting' || prev === 'disconnected')
    ) {
      const cachedDetail = queryClient.getQueryData<DataEnvelope<ProjectAnalysis>>([
        'project-analysis',
        projectId,
        analysisId,
        apiClient.mode,
        apiClient.baseUrl,
      ])?.data;
      const cachedListState = queryClient
        .getQueryData<DataEnvelope<ProjectAnalysis[]>>([
          'project-analyses',
          projectId,
          apiClient.mode,
          apiClient.baseUrl,
        ])
        ?.data.find((item) => item.id === analysisId)?.state;

      const shouldResync =
        trackingStatusRef.current.kind === 'transient_error' ||
        isActiveAnalysisState(cachedDetail?.state) ||
        isActiveAnalysisState(cachedListState) ||
        isActiveAnalysisState(knownStateRef.current);

      if (shouldResync) {
        consecutiveFailuresRef.current = 0;
        setTrackingStatus(INITIAL_ANALYSIS_TRACKING_STATUS);
        void queryClient.invalidateQueries({
          queryKey: ['project-analysis', projectId, analysisId, apiClient.mode, apiClient.baseUrl],
        });
      }
    }
  }, [analysisId, apiClient.baseUrl, apiClient.mode, projectId, queryClient, sseState]);

  useEffect(() => {
    const analysis = query.data?.data;
    if (!projectId || !analysis) {
      return;
    }
    // Strict project isolation: never let a response from another project mutate current caches.
    if (analysis.projectId !== projectId) {
      return;
    }

    const activeKey = `${apiClient.mode}|${apiClient.baseUrl}|${projectId}|${analysis.id}`;
    if (isActiveAnalysisState(analysis.state)) {
      observedActiveRef.current.add(activeKey);
    }

    const listKey = ['project-analyses', projectId, apiClient.mode, apiClient.baseUrl] as const;
    const cachedList = queryClient.getQueryData<DataEnvelope<ProjectAnalysis[]>>(listKey);
    const existingListItem = cachedList?.data.find((item) => item.id === analysis.id);
    const listWasActive = Boolean(
      existingListItem && isActiveAnalysisState(existingListItem.state),
    );

    if (existingListItem && cachedList) {
      const reconciled = reconcileAnalysisListItem(existingListItem, analysis);
      if (reconciled !== existingListItem) {
        queryClient.setQueryData<DataEnvelope<ProjectAnalysis[]>>(listKey, {
          ...cachedList,
          data: cachedList.data.map((item) => (item.id === analysis.id ? reconciled : item)),
        });
      }
    }

    if (isTerminalAnalysisState(analysis.state)) {
      const terminalKey = `${activeKey}|${analysis.state}`;
      const transitionedFromActive = listWasActive || observedActiveRef.current.has(activeKey);

      if (transitionedFromActive && !syncedTerminalRef.current.has(terminalKey)) {
        syncedTerminalRef.current.add(terminalKey);
        observedActiveRef.current.delete(activeKey);

        void queryClient.invalidateQueries({ queryKey: listKey });
        if (analysis.state === 'SUCCEEDED') {
          void queryClient.invalidateQueries({
            queryKey: ['architecture', projectId, apiClient.mode, apiClient.baseUrl],
          });
          void queryClient.invalidateQueries({
            queryKey: ['projects', apiClient.mode, apiClient.baseUrl],
          });
          void queryClient.invalidateQueries({
            queryKey: ['overview', apiClient.mode, apiClient.baseUrl],
          });
        }
      }
    }
  }, [apiClient.baseUrl, apiClient.mode, projectId, query.data, queryClient]);

  const refetchRef = useRef(query.refetch);
  refetchRef.current = query.refetch;

  const retryTracking = useCallback(async () => {
    if (!projectId || !analysisId) {
      return;
    }
    consecutiveFailuresRef.current = 0;
    setTrackingStatus(INITIAL_ANALYSIS_TRACKING_STATUS);
    await refetchRef.current();
  }, [analysisId, projectId]);

  return {
    ...query,
    trackingStatus,
    retryTracking,
  };
}

export function useStartProjectAnalysis(projectId: string | null | undefined) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (input?: StartProjectAnalysisInput) => {
      const targetProjectId = projectId!;
      return apiClient.startProjectAnalysis(targetProjectId, input);
    },
    onSuccess: (envelope) => {
      const targetProjectId = envelope.data.projectId;
      queryClient.setQueryData(
        ['project-analysis', targetProjectId, envelope.data.id, apiClient.mode, apiClient.baseUrl],
        envelope,
      );
      const listKey = [
        'project-analyses',
        targetProjectId,
        apiClient.mode,
        apiClient.baseUrl,
      ] as const;
      const cachedList = queryClient.getQueryData<DataEnvelope<ProjectAnalysis[]>>(listKey);
      if (cachedList) {
        const listItem = toListAnalysisItem(envelope.data);
        const withoutDup = cachedList.data.filter((item) => item.id !== listItem.id);
        queryClient.setQueryData<DataEnvelope<ProjectAnalysis[]>>(listKey, {
          ...cachedList,
          data: [listItem, ...withoutDup],
        });
      }
      void queryClient.invalidateQueries({ queryKey: listKey });
      void queryClient.invalidateQueries({
        queryKey: ['architecture', targetProjectId, apiClient.mode, apiClient.baseUrl],
      });
    },
  });
}

export function useCancelProjectAnalysis(projectId: string | null | undefined) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (analysisId: string) => {
      const targetProjectId = projectId!;
      return apiClient.cancelProjectAnalysis(targetProjectId, analysisId);
    },
    onSuccess: (envelope) => {
      const targetProjectId = envelope.data.projectId;
      queryClient.setQueryData(
        ['project-analysis', targetProjectId, envelope.data.id, apiClient.mode, apiClient.baseUrl],
        envelope,
      );
      const listKey = [
        'project-analyses',
        targetProjectId,
        apiClient.mode,
        apiClient.baseUrl,
      ] as const;
      const cachedList = queryClient.getQueryData<DataEnvelope<ProjectAnalysis[]>>(listKey);
      if (cachedList) {
        queryClient.setQueryData<DataEnvelope<ProjectAnalysis[]>>(listKey, {
          ...cachedList,
          data: cachedList.data.map((item) =>
            item.id === envelope.data.id ? toListAnalysisItem({ ...item, ...envelope.data }) : item,
          ),
        });
      }
      void queryClient.invalidateQueries({ queryKey: listKey });
      void queryClient.invalidateQueries({
        queryKey: ['architecture', targetProjectId, apiClient.mode, apiClient.baseUrl],
      });
    },
  });
}
