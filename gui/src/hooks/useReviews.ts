import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import type { ReviewFilterParams } from '@/types/domain';

export function useReviews(filters: ReviewFilterParams) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: [
      'reviews',
      apiClient.mode,
      apiClient.baseUrl,
      filters.projectId ?? null,
      filters.taskId ?? null,
      filters.verdict ?? 'ALL',
      filters.query ?? '',
    ],
    queryFn: ({ signal }) => apiClient.listReviews(filters, signal),
    placeholderData: keepPreviousData,
  });
}

export function useReviewDetail(reviewId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['review', reviewId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getReview(reviewId!, signal),
    enabled: Boolean(reviewId),
  });
}
