import { useQuery } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';

export function useProjectArchitecture(projectId: string | null | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['architecture', projectId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getProjectArchitecture(projectId!, signal),
    enabled: Boolean(projectId),
  });
}
