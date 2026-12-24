import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';

/**
 * Lists all reviews for a specific task (`GET /api/v1/tasks/{taskId}/reviews`), oldest first.
 * Cache key is strictly scoped to `taskId` to prevent cross-task collisions.
 */
export function useTaskReviews(taskId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['task-reviews', taskId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.listTaskReviews(taskId!, signal),
    enabled: Boolean(taskId),
  });
}

/**
 * Fetches a single review by its composite identity `(taskId, reviewNumber)`
 * (`GET /api/v1/tasks/{taskId}/reviews/{number}`).
 * Two tasks with the same review number occupy completely distinct cache keys.
 */
export function useTaskReviewDetail(taskId: string | undefined, reviewNumber: number | null) {
  const { apiClient } = useWorkspace();
  const validNumber =
    reviewNumber !== null && Number.isInteger(reviewNumber) && reviewNumber >= 1;

  return useQuery({
    queryKey: ['task-review', taskId, reviewNumber, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getTaskReview(taskId!, reviewNumber!, signal),
    enabled: Boolean(taskId) && validNumber,
  });
}

/**
 * Requests a fresh review of a finished task (`POST /api/v1/tasks/{taskId}/reviews`).
 * Returns immediately with a `RUNNING` review; completion arrives via `review.finished` SSE.
 */
export function useRequestTaskReview(taskId: string) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: () => apiClient.requestTaskReview(taskId),
    onSuccess: (envelope) => {
      queryClient.setQueryData(
        ['task-review', taskId, envelope.data.number, apiClient.mode, apiClient.baseUrl],
        envelope,
      );
      void queryClient.invalidateQueries({ queryKey: ['task-reviews', taskId] });
      void queryClient.invalidateQueries({ queryKey: ['task', taskId] });
    },
  });
}
