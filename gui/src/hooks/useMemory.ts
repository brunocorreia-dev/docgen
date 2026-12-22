import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import type {
  ConnectObsidianVaultInput,
  CreateMemoryNoteInput,
  MemoryFilterParams,
} from '@/types/domain';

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
      filters.state ?? 'ALL',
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

export function useCreateMemoryNote() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (input: CreateMemoryNoteInput) => apiClient.createMemoryNote(input),
    onSuccess: (envelope) => {
      queryClient.setQueryData(
        ['memory-entry', envelope.data.id, apiClient.mode, apiClient.baseUrl],
        envelope,
      );
      void queryClient.invalidateQueries({ queryKey: ['memory-entries'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-overview'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}

export function useConnectObsidianVault() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (input: ConnectObsidianVaultInput) => apiClient.connectObsidianVault(input),
    onSuccess: (envelope) => {
      queryClient.setQueryData(
        ['memory-overview', apiClient.mode, apiClient.baseUrl],
        envelope,
      );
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
    onSuccess: (envelope) => {
      queryClient.setQueryData(
        ['memory-overview', apiClient.mode, apiClient.baseUrl],
        envelope,
      );
      void queryClient.invalidateQueries({ queryKey: ['memory-entries'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-entry'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}

export function useSyncObsidianVault() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: () => apiClient.syncObsidianVault(),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['memory-overview'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-entries'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}

export function useUpdateMemoryEntry() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({
      entryId,
      content,
      title,
      baseHash,
    }: {
      entryId: string;
      content?: string;
      title?: string;
      baseHash?: string;
    }) => apiClient.updateMemoryEntry(entryId, { content, title, baseHash }),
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

export function useApproveMemoryNote() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (noteId: string) => apiClient.approveMemoryNote(noteId),
    onSuccess: (envelope) => {
      queryClient.setQueryData(
        ['memory-entry', envelope.data.id, apiClient.mode, apiClient.baseUrl],
        envelope,
      );
      void queryClient.invalidateQueries({ queryKey: ['memory-entries'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-overview'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}

export function useRejectMemoryNote() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (noteId: string) => apiClient.rejectMemoryNote(noteId),
    onSuccess: (_, rejectedId) => {
      void queryClient.cancelQueries({ queryKey: ['memory-entry', rejectedId] });
      queryClient.removeQueries({ queryKey: ['memory-entry', rejectedId], type: 'inactive' });
      void queryClient.invalidateQueries({ queryKey: ['memory-entries'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-overview'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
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
