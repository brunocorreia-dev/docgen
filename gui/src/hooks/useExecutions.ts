import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  getMaxLogSequence,
  mergePersistedExecutionLogs,
} from '@/features/executions/executionLogModel';
import type {
  ExecutionFilterParams,
  ExecutionLogEntry,
  ExecutionSummary,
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

/**
 * Progressive cursor-paginated execution history (`GET /tasks` pages -> per-task
 * `GET /tasks/{id}/executions`, or direct `GET /tasks/{taskId}` + `/executions` when
 * `filters.taskId` is provided). Prevents repeated/invalid cursor loops and deduplicates
 * executions across pages.
 */
export function usePaginatedExecutions(filters: ExecutionFilterParams) {
  const { apiClient } = useWorkspace();

  const query = useInfiniteQuery({
    queryKey: [
      'executions',
      'paginated',
      apiClient.mode,
      apiClient.baseUrl,
      filters.projectId ?? null,
      filters.taskId ?? null,
      filters.status ?? 'ALL',
      filters.agent ?? 'ALL',
      filters.query ?? '',
    ],
    initialPageParam: null as string | null,
    queryFn: ({ pageParam, signal }) =>
      apiClient.listExecutionsPage(
        filters,
        pageParam ? { cursor: pageParam, limit: 100 } : undefined,
        signal,
      ),
    getNextPageParam: (lastPage, allPages) => {
      const candidate = lastPage.data.nextCursor;
      if (!candidate || candidate.trim().length === 0) {
        return undefined;
      }
      // Guard against invalid/repeated backend cursors causing infinite pagination loops.
      const priorCursors = new Set(
        allPages
          .slice(0, -1)
          .map((p) => p.data.nextCursor)
          .filter((c): c is string => Boolean(c)),
      );
      if (priorCursors.has(candidate)) {
        return undefined;
      }
      return candidate;
    },
  });

  const pages = query.data?.pages ?? [];
  const byId = new Map<string, ExecutionSummary>();
  let scannedTasks = 0;
  for (const page of pages) {
    scannedTasks += page.data.scannedTasks;
    for (const item of page.data.items) {
      if (!byId.has(item.id)) {
        byId.set(item.id, item);
      }
    }
  }

  const executions = Array.from(byId.values()).sort(
    (a, b) => Date.parse(b.startedAt) - Date.parse(a.startedAt),
  );

  return {
    ...query,
    executions,
    scannedTasks,
    loadedPages: pages.length,
  };
}

export function useExecutionDetail(executionId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['execution', executionId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getExecution(executionId!, signal),
    enabled: Boolean(executionId),
  });
}

const LOG_SYNC_DEBOUNCE_MS = 80;
const MAX_EXECUTION_LOG_PAGE_LIMIT = 500;

export interface SynchronizedExecutionLogsState {
  logs: ExecutionLogEntry[];
  lastSequence: number;
  isSyncing: boolean;
  syncError: unknown;
  syncNewerLogs: () => Promise<void>;
  resetIncrementalLogs: () => void;
}

/**
 * Authoritative execution log synchronizer (P2-02).
 *
 * Uses persisted `sequence` from `GET /api/v1/executions/{executionId}/log` as the sole
 * identity and ordering key. Incoming `execution.log` SSE events (which do not carry `sequence`)
 * trigger coalesced, single-flight incremental REST pulls (`?after=<lastSequence>&limit=500`),
 * draining multi-page bursts completely without ever creating REST/SSE duplicates or dropping
 * legitimate repeated messages that have distinct sequence numbers.
 */
export function useSynchronizedExecutionLogs(
  executionId: string | undefined,
  baseLogs: readonly ExecutionLogEntry[],
): SynchronizedExecutionLogsState {
  const { apiClient, dataMode, sseState, subscribeRealtimeEvents } = useWorkspace();
  const [incrementalLogs, setIncrementalLogs] = useState<ExecutionLogEntry[]>([]);
  const [isSyncing, setIsSyncing] = useState(false);
  const [syncError, setSyncError] = useState<unknown>(null);

  const logs = useMemo(
    () => mergePersistedExecutionLogs(baseLogs, incrementalLogs),
    [baseLogs, incrementalLogs],
  );
  const lastSequence = useMemo(() => getMaxLogSequence(logs), [logs]);

  const lastSequenceRef = useRef(lastSequence);
  lastSequenceRef.current = lastSequence;

  const contextGenRef = useRef(0);
  const inFlightRef = useRef(false);
  const pendingFollowUpRef = useRef(false);
  const debounceTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const activeControllerRef = useRef<AbortController | null>(null);
  const prevSseStateRef = useRef(sseState);

  const clearScheduledSync = useCallback(() => {
    if (debounceTimerRef.current !== null) {
      clearTimeout(debounceTimerRef.current);
      debounceTimerRef.current = null;
    }
  }, []);

  const syncNewerLogs = useCallback(async () => {
    if (!executionId) return;
    if (inFlightRef.current) {
      pendingFollowUpRef.current = true;
      return;
    }

    clearScheduledSync();
    const generation = contextGenRef.current;
    const controller = new AbortController();
    activeControllerRef.current = controller;
    inFlightRef.current = true;
    pendingFollowUpRef.current = false;
    setIsSyncing(true);
    setSyncError(null);

    try {
      let cursor = lastSequenceRef.current;
      // Drain all available persisted pages up to OpenAPI max (limit=500 per request).
      while (true) {
        if (controller.signal.aborted || generation !== contextGenRef.current) {
          return;
        }
        const envelope = await apiClient.getExecutionLog(
          executionId,
          { after: cursor, limit: MAX_EXECUTION_LOG_PAGE_LIMIT },
          controller.signal,
        );
        if (controller.signal.aborted || generation !== contextGenRef.current) {
          return;
        }

        const page = envelope.data;
        if (page.length > 0) {
          setIncrementalLogs((prev) => mergePersistedExecutionLogs(prev, page));
          const pageMax = getMaxLogSequence(page);
          if (pageMax > cursor) {
            cursor = pageMax;
            lastSequenceRef.current = pageMax;
          } else {
            break;
          }
        }

        if (page.length < MAX_EXECUTION_LOG_PAGE_LIMIT) {
          break;
        }
      }
    } catch (error) {
      const isAbort =
        controller.signal.aborted ||
        (error instanceof DOMException && error.name === 'AbortError') ||
        (error instanceof Error && error.name === 'AbortError');
      if (!isAbort && generation === contextGenRef.current) {
        setSyncError(error);
      }
    } finally {
      if (activeControllerRef.current === controller) {
        activeControllerRef.current = null;
      }
      inFlightRef.current = false;
      if (generation === contextGenRef.current) {
        setIsSyncing(false);
        if (pendingFollowUpRef.current) {
          pendingFollowUpRef.current = false;
          void syncNewerLogs();
        }
      }
    }
  }, [apiClient, clearScheduledSync, executionId]);

  const scheduleCoalescedSync = useCallback(() => {
    if (!executionId) return;
    if (inFlightRef.current) {
      pendingFollowUpRef.current = true;
      return;
    }
    if (debounceTimerRef.current !== null) {
      return;
    }
    debounceTimerRef.current = setTimeout(() => {
      debounceTimerRef.current = null;
      void syncNewerLogs();
    }, LOG_SYNC_DEBOUNCE_MS);
  }, [executionId, syncNewerLogs]);

  // Reset incremental logs and abort any in-flight sync whenever executionId or workspace changes.
  useEffect(() => {
    contextGenRef.current += 1;
    clearScheduledSync();
    activeControllerRef.current?.abort();
    activeControllerRef.current = null;
    inFlightRef.current = false;
    pendingFollowUpRef.current = false;
    setIncrementalLogs([]);
    setSyncError(null);
    setIsSyncing(false);

    return () => {
      contextGenRef.current += 1;
      clearScheduledSync();
      activeControllerRef.current?.abort();
      activeControllerRef.current = null;
    };
  }, [executionId, apiClient.mode, apiClient.baseUrl, clearScheduledSync]);

  // Subscribe to SSE `execution.log` (coalesced pull trigger) and `stream.reset` (immediate resync).
  useEffect(() => {
    if (!executionId || dataMode === 'demo') {
      return;
    }
    return subscribeRealtimeEvents((event) => {
      if (event.type === 'stream.reset') {
        void syncNewerLogs();
        return;
      }
      if (event.type === 'execution.log' && event.executionId === executionId) {
        scheduleCoalescedSync();
      }
    });
  }, [dataMode, executionId, scheduleCoalescedSync, subscribeRealtimeEvents, syncNewerLogs]);

  // Recover missed log lines automatically when SSE transitions back to `connected`.
  useEffect(() => {
    const prev = prevSseStateRef.current;
    prevSseStateRef.current = sseState;
    if (
      executionId &&
      dataMode === 'live' &&
      sseState === 'connected' &&
      (prev === 'reconnecting' || prev === 'disconnected' || prev === 'unavailable')
    ) {
      void syncNewerLogs();
    }
  }, [dataMode, executionId, sseState, syncNewerLogs]);

  const resetIncrementalLogs = useCallback(() => {
    setIncrementalLogs([]);
    setSyncError(null);
  }, []);

  return {
    logs,
    lastSequence,
    isSyncing,
    syncError,
    syncNewerLogs,
    resetIncrementalLogs,
  };
}
