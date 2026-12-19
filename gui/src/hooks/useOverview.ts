import { useQuery } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';

export function useOverview() {
  const { apiClient, sessionStatus } = useWorkspace();

  return useQuery({
    queryKey: ['overview', apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getOverview(signal),
    enabled: sessionStatus === 'ready',
  });
}
