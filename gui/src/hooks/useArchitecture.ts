import { useEffect, useRef } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import type { DataEnvelope } from '@/services/api/docgenClient';
import type {
  AnalysisState,
  CodeSnippetSearchParams,
  ProjectAnalysis,
  StartProjectAnalysisInput,
} from '@/types/domain';

export function isActiveAnalysisState(state: AnalysisState | null | undefined): boolean {
  return state === 'PENDING' || state === 'RUNNING';
}

export function isTerminalAnalysisState(state: AnalysisState | null | undefined): boolean {
  return state === 'SUCCEEDED' || state === 'FAILED' || state === 'CANCELLED';
}

function toListAnalysisItem(analysis: ProjectAnalysis): ProjectAnalysis {
  // Preserve OpenAPI 0.7.0-draft list item contract (`report` is always null in list responses).
  return {
    ...analysis,
    report: null,
  };
}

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

  return useQuery({
    queryKey: ['project-analyses', projectId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.listProjectAnalyses(projectId!, signal),
    enabled: Boolean(projectId),
    retry: false,
  });
}

/**
 * Fetches one AI analysis with its full report once SUCCEEDED (`GET .../analyses/{analysisId}`).
 * Per docs/api/frontend-integration.md §9, polls every 1.5s while PENDING/RUNNING to display
 * stage/percent progress.
 *
 * P2-03 synchronization guarantee: when polling observes a state transition (including terminal
 * `SUCCEEDED`, `FAILED`, or `CANCELLED` states) without relying on SSE, it synchronously reconciles
 * the `['project-analyses', projectId, ...]` list cache (preserving `report: null` per OpenAPI)
 * and invalidates the list + architecture caches once so buttons unlock and the map updates even
 * when SSE is unavailable.
 */
export function useProjectAnalysis(
  projectId: string | null | undefined,
  analysisId: string | null | undefined,
) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();
  const observedActiveRef = useRef<Set<string>>(new Set());
  const syncedTerminalRef = useRef<Set<string>>(new Set());

  const query = useQuery({
    queryKey: ['project-analysis', projectId, analysisId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getProjectAnalysis(projectId!, analysisId!, signal),
    enabled: Boolean(projectId && analysisId),
    refetchInterval: (q) => {
      if (q.state.status === 'error') {
        return false;
      }
      const data = q.state.data?.data;
      if (!data || data.projectId !== projectId) {
        return false;
      }
      return isActiveAnalysisState(data.state) ? 1500 : false;
    },
  });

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
    const listStateChanged = Boolean(existingListItem && existingListItem.state !== analysis.state);
    const listWasActive = Boolean(
      existingListItem && isActiveAnalysisState(existingListItem.state),
    );

    if (listStateChanged && cachedList) {
      queryClient.setQueryData<DataEnvelope<ProjectAnalysis[]>>(listKey, {
        ...cachedList,
        data: cachedList.data.map((item) =>
          item.id === analysis.id ? toListAnalysisItem({ ...item, ...analysis }) : item,
        ),
      });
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

  return query;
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
