import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';

export function useSettings() {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['settings', apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getSettings(signal),
  });
}

export function useUpdateSettings() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (updates: Record<string, boolean | string | number>) =>
      apiClient.updateSettings(updates),
    onSuccess: (envelope) => {
      queryClient.setQueryData(['settings', apiClient.mode, apiClient.baseUrl], envelope);
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}
