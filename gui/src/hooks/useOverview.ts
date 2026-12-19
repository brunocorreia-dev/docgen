import { useQuery } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';

export function useOverview() {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['overview', apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getOverview(signal),
  });
}
