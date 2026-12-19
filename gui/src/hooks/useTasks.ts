import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import type { TaskActionInput, TaskFilterParams } from '@/types/domain';

export type TaskLifecycleAction = 'approve' | 'cancel' | 'resume';

export function useTasks(filters: TaskFilterParams) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: [
      'tasks',
      apiClient.mode,
      apiClient.baseUrl,
      filters.projectId ?? null,
      filters.status ?? 'ALL',
      filters.query ?? '',
    ],
    queryFn: ({ signal }) => apiClient.listTasks(filters, signal),
  });
}

export function useTaskDetail(taskId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['task', taskId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getTask(taskId!, signal),
    enabled: Boolean(taskId),
  });
}

/**
 * Executes a human-confirmed task lifecycle transition (approve, cancel, or resume)
 * and updates cached task, task list, and overview queries atomically.
 */
export function useTaskAction(taskId: string) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({ action, input }: { action: TaskLifecycleAction; input?: TaskActionInput }) => {
      switch (action) {
        case 'approve':
          return apiClient.approveTask(taskId, input);
        case 'cancel':
          return apiClient.cancelTask(taskId, input);
        case 'resume':
          return apiClient.resumeTask(taskId, input);
      }
    },
    onSuccess: (envelope) => {
      queryClient.setQueryData(['task', taskId, apiClient.mode, apiClient.baseUrl], envelope);
      void queryClient.invalidateQueries({ queryKey: ['tasks'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}
