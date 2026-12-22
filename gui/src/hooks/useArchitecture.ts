import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import type { CodeSnippetSearchParams } from '@/types/domain';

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
