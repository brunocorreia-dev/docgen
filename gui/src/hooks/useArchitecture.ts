import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import type { CodeSnippetSearchParams, StartProjectAnalysisInput } from '@/types/domain';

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
 * Used on mount/reload to discover any in-progress or recently completed analysis (§9).
 */
export function useProjectAnalyses(projectId: string | null | undefined) {
  const { apiClient } = useWorkspace();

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
 * stage/percent progress (progress is not emitted as SSE; state transitions arrive via `analysis.state_changed`).
 */
export function useProjectAnalysis(
  projectId: string | null | undefined,
  analysisId: string | null | undefined,
) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['project-analysis', projectId, analysisId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getProjectAnalysis(projectId!, analysisId!, signal),
    enabled: Boolean(projectId && analysisId),
    refetchInterval: (query) => {
      const state = query.state.data?.data.state;
      return state === 'PENDING' || state === 'RUNNING' ? 1500 : false;
    },
  });
}

export function useStartProjectAnalysis(projectId: string | null | undefined) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (input?: StartProjectAnalysisInput) =>
      apiClient.startProjectAnalysis(projectId!, input),
    onSuccess: (envelope) => {
      queryClient.setQueryData(
        ['project-analysis', projectId, envelope.data.id, apiClient.mode, apiClient.baseUrl],
        envelope,
      );
      void queryClient.invalidateQueries({ queryKey: ['project-analyses', projectId] });
      void queryClient.invalidateQueries({ queryKey: ['architecture', projectId] });
    },
  });
}

export function useCancelProjectAnalysis(projectId: string | null | undefined) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (analysisId: string) => apiClient.cancelProjectAnalysis(projectId!, analysisId),
    onSuccess: (envelope) => {
      queryClient.setQueryData(
        ['project-analysis', projectId, envelope.data.id, apiClient.mode, apiClient.baseUrl],
        envelope,
      );
      void queryClient.invalidateQueries({ queryKey: ['project-analyses', projectId] });
      void queryClient.invalidateQueries({ queryKey: ['architecture', projectId] });
    },
  });
}
