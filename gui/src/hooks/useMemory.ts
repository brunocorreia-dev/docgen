import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import type { ConnectObsidianVaultInput, MemoryFilterParams } from '@/types/domain';

export function useMemoryOverview() {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['memory-overview', apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getMemoryOverview(signal),
  });
}

export function useMemoryEntries(filters: MemoryFilterParams) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: [
      'memory-entries',
      apiClient.mode,
      apiClient.baseUrl,
      filters.source ?? 'ALL',
      filters.scope ?? 'ALL',
      filters.category ?? 'ALL',
      filters.projectId ?? null,
      filters.query ?? '',
    ],
    queryFn: ({ signal }) => apiClient.listMemoryEntries(filters, signal),
    placeholderData: keepPreviousData,
  });
}

export function useMemoryEntryDetail(entryId: string | null | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['memory-entry', entryId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getMemoryEntry(entryId!, signal),
    enabled: Boolean(entryId),
  });
}

export function useConnectObsidianVault() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (input: ConnectObsidianVaultInput) => apiClient.connectObsidianVault(input),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['memory-overview'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-entries'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}

export function useDisconnectObsidianVault() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: () => apiClient.disconnectObsidianVault(),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['memory-overview'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-entries'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-entry'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}

export function useUpdateMemoryEntry() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({ entryId, content }: { entryId: string; content: string }) =>
      apiClient.updateMemoryEntry(entryId, { content }),
    onSuccess: (envelope) => {
      queryClient.setQueryData(
        ['memory-entry', envelope.data.id, apiClient.mode, apiClient.baseUrl],
        envelope,
      );
      void queryClient.invalidateQueries({ queryKey: ['memory-entries'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-overview'] });
    },
  });
}

export function useDeleteMemoryEntry() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (entryId: string) => apiClient.deleteMemoryEntry(entryId),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['memory-entries'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-entry'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-overview'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}
