import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';

export function useModelProviders() {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['model-providers', apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.listModelProviders(signal),
  });
}

export function useSelectModel() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({ providerId, modelName }: { providerId: string; modelName: string }) =>
      apiClient.selectModel(providerId, modelName),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['model-providers'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}
