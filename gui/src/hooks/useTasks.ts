import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import { isApiError } from '@/services/api/errors';
import type { TaskActionInput, TaskFilterParams, TaskRejectionInput } from '@/types/domain';

export type TaskLifecycleAction = 'approve' | 'reject' | 'cancel' | 'resume';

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

export type TaskActionPayload =
  | { action: 'approve' | 'cancel' | 'resume'; input?: TaskActionInput }
  | { action: 'reject'; input: TaskRejectionInput };

/**
 * Executes a human-confirmed task lifecycle transition (approve, reject, cancel, or resume)
 * and updates cached task, task list, and overview queries atomically.
 *
 * Per docs/api/frontend-integration.md §4: on 409 `INVALID_STATE` or `APPROVAL_OUTDATED`,
 * refreshes task state/plan automatically so the user sees the latest Backend truth.
 */
export function useTaskAction(taskId: string) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (payload: TaskActionPayload) => {
      switch (payload.action) {
        case 'approve':
          return apiClient.approveTask(taskId, payload.input);
        case 'reject':
          return apiClient.rejectTask(taskId, payload.input);
        case 'cancel':
          return apiClient.cancelTask(taskId, payload.input);
        case 'resume':
          return apiClient.resumeTask(taskId, payload.input);
      }
    },
    onSuccess: (envelope) => {
      queryClient.setQueryData(['task', taskId, apiClient.mode, apiClient.baseUrl], envelope);
      void queryClient.invalidateQueries({ queryKey: ['tasks'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
    onError: (error) => {
      if (
        isApiError(error) &&
        error.kind === 'CONFLICT' &&
        (error.code === 'INVALID_STATE' || error.code === 'APPROVAL_OUTDATED')
      ) {
        void queryClient.invalidateQueries({ queryKey: ['task', taskId] });
        void queryClient.invalidateQueries({ queryKey: ['tasks'] });
      }
    },
  });
}
