import {
  QueryClient,
  QueryClientProvider,
  useQueryClient,
} from '@tanstack/react-query';
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from 'react';
import { resolveRuntimeConfig, type ApiRuntimeConfig } from '@/services/api/config';
import { createDocGenClient, type DocGenApiClient } from '@/services/api/docgenClient';
import { isApiError } from '@/services/api/errors';
import { SseClient, type SseConnectionState } from '@/services/events/sseClient';
import type { DataMode, RealtimeEvent } from '@/types/domain';

export type RealtimeEventListener = (event: RealtimeEvent) => void;

export interface WorkspaceContextValue {
  apiClient: DocGenApiClient;
  dataMode: DataMode;
  baseUrl: string;
  activeProjectId: string | null;
  setActiveProjectId: (projectId: string | null) => void;
  sseState: SseConnectionState;
  sseReconnectAttempt: number;
  reconnectSse: () => void;
  subscribeRealtimeEvents: (listener: RealtimeEventListener) => () => void;
  isOnline: boolean;
}

const WorkspaceContext = createContext<WorkspaceContextValue | null>(null);

export function createAppQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 15_000,
        refetchOnWindowFocus: false,
        retry: (failureCount, error) => {
          if (isApiError(error) && !error.retryable) {
            return false;
          }
          return failureCount < 1;
        },
      },
    },
  });
}

/**
 * Translates incoming SSE events into deterministic TanStack Query invalidations.
 * Follows docs/api/frontend-integration.md §5: REST endpoints remain the source of truth;
 * `stream.reset` forces a full reload of all active views when event replay is impossible.
 */
export function handleRealtimeEvent(queryClient: QueryClient, event: RealtimeEvent): void {
  switch (event.type) {
    case 'stream.reset':
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
      void queryClient.invalidateQueries({ queryKey: ['tasks'] });
      void queryClient.invalidateQueries({ queryKey: ['task'] });
      void queryClient.invalidateQueries({ queryKey: ['executions'] });
      void queryClient.invalidateQueries({ queryKey: ['execution'] });
      void queryClient.invalidateQueries({ queryKey: ['agents'] });
      void queryClient.invalidateQueries({ queryKey: ['reviews'] });
      void queryClient.invalidateQueries({ queryKey: ['documents'] });
      break;
    case 'task.created':
    case 'task.state_changed':
    case 'task.updated':
    case 'task.step_started':
    case 'task.step_completed':
    case 'step.completed':
    case 'task.progress':
    case 'task.failed':
    case 'task.completed':
    case 'review.completed':
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
      void queryClient.invalidateQueries({ queryKey: ['tasks'] });
      void queryClient.invalidateQueries({ queryKey: ['executions'] });
      void queryClient.invalidateQueries({ queryKey: ['agents'] });
      if (event.type === 'review.completed') {
        void queryClient.invalidateQueries({ queryKey: ['reviews'] });
      }
      if (event.taskId) {
        void queryClient.invalidateQueries({ queryKey: ['task', event.taskId] });
      }
      if (event.executionId) {
        void queryClient.invalidateQueries({ queryKey: ['execution', event.executionId] });
      }
      break;
    case 'agent.activity':
    case 'tool.result':
    case 'execution.started':
    case 'execution.progress':
    case 'execution.failed':
    case 'execution.completed':
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
      void queryClient.invalidateQueries({ queryKey: ['executions'] });
      void queryClient.invalidateQueries({ queryKey: ['agents'] });
      if (event.taskId) {
        void queryClient.invalidateQueries({ queryKey: ['task', event.taskId] });
      }
      if (event.executionId) {
        void queryClient.invalidateQueries({ queryKey: ['execution', event.executionId] });
      }
      break;
    case 'execution.log':
      // High-frequency log lines are streamed directly to subscribed log viewers without
      // triggering redundant REST refetches on every single line.
      break;
  }
}

interface WorkspaceStateProviderProps {
  apiClient: DocGenApiClient;
  enableRealtime: boolean;
  sseEventSourceFactory?: (url: string) => EventSource;
  children: ReactNode;
}

function WorkspaceStateProvider({
  apiClient,
  enableRealtime,
  sseEventSourceFactory,
  children,
}: WorkspaceStateProviderProps) {
  const queryClient = useQueryClient();
  const [activeProjectId, setActiveProjectId] = useState<string | null>(null);
  const [sseState, setSseState] = useState<SseConnectionState>(
    apiClient.mode === 'demo' ? 'demo_static' : 'idle',
  );
  const [sseReconnectAttempt, setSseReconnectAttempt] = useState(0);
  const [isOnline, setIsOnline] = useState<boolean>(() =>
    typeof navigator !== 'undefined' ? navigator.onLine !== false : true,
  );

  const sseClientRef = useRef<SseClient | null>(null);
  const listenersRef = useRef<Set<RealtimeEventListener>>(new Set());

  useEffect(() => {
    const onOnline = () => setIsOnline(true);
    const onOffline = () => setIsOnline(false);
    window.addEventListener('online', onOnline);
    window.addEventListener('offline', onOffline);
    return () => {
      window.removeEventListener('online', onOnline);
      window.removeEventListener('offline', onOffline);
    };
  }, []);

  useEffect(() => {
    if (apiClient.mode === 'demo') {
      sseClientRef.current = null;
      setSseState('demo_static');
      setSseReconnectAttempt(0);
      return;
    }
    if (!enableRealtime) {
      sseClientRef.current = null;
      return;
    }

    const sseClient = new SseClient({
      url: `${apiClient.baseUrl}/api/v1/events`,
      eventSourceFactory: sseEventSourceFactory,
      onEvent: (event) => {
        handleRealtimeEvent(queryClient, event);
        for (const listener of listenersRef.current) {
          listener(event);
        }
      },
      onStateChange: (nextState, attempt) => {
        setSseState(nextState);
        setSseReconnectAttempt(attempt);
      },
    });
    sseClientRef.current = sseClient;
    sseClient.start();
    return () => {
      sseClient.stop();
      sseClientRef.current = null;
    };
  }, [apiClient, enableRealtime, queryClient, sseEventSourceFactory]);

  const reconnectSse = useCallback(() => {
    sseClientRef.current?.reconnectNow();
  }, []);

  const subscribeRealtimeEvents = useCallback((listener: RealtimeEventListener) => {
    listenersRef.current.add(listener);
    return () => {
      listenersRef.current.delete(listener);
    };
  }, []);

  const value = useMemo<WorkspaceContextValue>(
    () => ({
      apiClient,
      dataMode: apiClient.mode,
      baseUrl: apiClient.baseUrl,
      activeProjectId,
      setActiveProjectId,
      sseState,
      sseReconnectAttempt,
      reconnectSse,
      subscribeRealtimeEvents,
      isOnline,
    }),
    [
      apiClient,
      activeProjectId,
      sseState,
      sseReconnectAttempt,
      reconnectSse,
      subscribeRealtimeEvents,
      isOnline,
    ],
  );

  return <WorkspaceContext.Provider value={value}>{children}</WorkspaceContext.Provider>;
}

export interface AppProvidersProps {
  children: ReactNode;
  config?: ApiRuntimeConfig;
  apiClient?: DocGenApiClient;
  queryClient?: QueryClient;
  enableRealtime?: boolean;
  sseEventSourceFactory?: (url: string) => EventSource;
}

export function AppProviders({
  children,
  config,
  apiClient: providedClient,
  queryClient: providedQueryClient,
  enableRealtime = true,
  sseEventSourceFactory,
}: AppProvidersProps) {
  const [queryClient] = useState(() => providedQueryClient ?? createAppQueryClient());
  const apiClient = useMemo(
    () => providedClient ?? createDocGenClient(config ?? resolveRuntimeConfig()),
    [providedClient, config],
  );

  return (
    <QueryClientProvider client={queryClient}>
      <WorkspaceStateProvider
        apiClient={apiClient}
        enableRealtime={enableRealtime}
        sseEventSourceFactory={sseEventSourceFactory}
      >
        {children}
      </WorkspaceStateProvider>
    </QueryClientProvider>
  );
}

export function useWorkspace(): WorkspaceContextValue {
  const ctx = useContext(WorkspaceContext);
  if (!ctx) {
    throw new Error('useWorkspace must be used within AppProviders.');
  }
  return ctx;
}
