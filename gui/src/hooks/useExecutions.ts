import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  ExecutionLogLevelSchema,
  type ExecutionFilterParams,
  type ExecutionLogEntry,
} from '@/types/domain';

export function useExecutions(filters: ExecutionFilterParams) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: [
      'executions',
      apiClient.mode,
      apiClient.baseUrl,
      filters.projectId ?? null,
      filters.taskId ?? null,
      filters.status ?? 'ALL',
      filters.agent ?? 'ALL',
      filters.query ?? '',
    ],
    queryFn: ({ signal }) => apiClient.listExecutions(filters, signal),
  });
}

export function useExecutionDetail(executionId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['execution', executionId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getExecution(executionId!, signal),
    enabled: Boolean(executionId),
  });
}

/**
 * Subscribes to live `execution.log` SSE events scoped to a single executionId
 * and keeps them deduplicated in memory so the log viewer updates without reloading.
 * Never appends synthetic logs in demo mode.
 */
export function useLiveExecutionLogs(executionId: string | undefined): ExecutionLogEntry[] {
  const { dataMode, subscribeRealtimeEvents } = useWorkspace();
  const [liveLogs, setLiveLogs] = useState<ExecutionLogEntry[]>([]);

  useEffect(() => {
    setLiveLogs([]);
    if (!executionId || dataMode === 'demo') {
      return;
    }

    return subscribeRealtimeEvents((event) => {
      if (event.type === 'stream.reset') {
        // Authoritative log list will be re-fetched via REST invalidation.
        setLiveLogs([]);
        return;
      }
      if (event.type !== 'execution.log' || event.executionId !== executionId) {
        return;
      }

      const rawMessage = event.payload.message;
      if (typeof rawMessage !== 'string') {
        return;
      }

      const parsedLevel = ExecutionLogLevelSchema.safeParse(
        typeof event.payload.level === 'string' ? event.payload.level.toUpperCase() : 'INFO',
      );
      const source =
        typeof event.payload.source === 'string'
          ? event.payload.source
          : typeof event.payload.agentId === 'string'
            ? event.payload.agentId
            : null;

      const entry: ExecutionLogEntry = {
        id: event.id,
        timestamp: event.timestamp,
        level: parsedLevel.success ? parsedLevel.data : 'INFO',
        message: rawMessage,
        source,
      };

      setLiveLogs((prev) => {
        if (prev.some((existing) => existing.id === entry.id)) {
          return prev;
        }
        return [...prev, entry];
      });
    });
  }, [dataMode, executionId, subscribeRealtimeEvents]);

  return liveLogs;
}
