import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import type { DocumentFilterParams } from '@/types/domain';

export function useDocuments(filters: DocumentFilterParams) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: [
      'documents',
      apiClient.mode,
      apiClient.baseUrl,
      filters.projectId ?? null,
      filters.kind ?? 'ALL',
      filters.query ?? '',
    ],
    queryFn: ({ signal }) => apiClient.listDocuments(filters, signal),
    placeholderData: keepPreviousData,
  });
}

export function useDocumentDetail(documentId: string | null | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['document', documentId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getDocument(documentId!, signal),
    enabled: Boolean(documentId),
  });
}
