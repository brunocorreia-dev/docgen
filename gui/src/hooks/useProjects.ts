import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import type { RegisterProjectInput } from '@/types/domain';

export function useProjects() {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['projects', apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.listProjects(signal),
  });
}

export function useProjectDetail(projectId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['project', projectId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getProject(projectId!, signal),
    enabled: Boolean(projectId),
  });
}

export function useRegisterProject() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (input: RegisterProjectInput) => apiClient.registerProject(input),
    onSuccess: () => {
      // Keep Overview, project selector, and Projects list synchronized without page reload.
      void queryClient.invalidateQueries({ queryKey: ['projects'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}
