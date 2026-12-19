import { useQuery } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';

export function useAgents() {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['agents', apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.listAgents(signal),
  });
}
