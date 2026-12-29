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
import { UiPreferencesProvider } from '@/preferences/UiPreferencesContext';
import type { UiPreferences } from '@/preferences/uiPreferences';
import { resolveRuntimeConfig, type ApiRuntimeConfig } from '@/services/api/config';
import { createDocGenClient, type DocGenApiClient } from '@/services/api/docgenClient';
import { isApiError } from '@/services/api/errors';
import {
  extractLaunchCodeFromHash,
  stripLaunchCodeFromLocation,
} from '@/services/api/session';
import { SseClient, type SseConnectionState } from '@/services/events/sseClient';
import type { DataMode, RealtimeEvent } from '@/types/domain';

export type RealtimeEventListener = (event: RealtimeEvent) => void;
export type SessionStatus = 'ready' | 'exchanging' | 'unauthenticated' | 'ended';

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
  sessionStatus: SessionStatus;
  sessionError: unknown;
  endSession: () => Promise<void>;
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
      void queryClient.invalidateQueries({ queryKey: ['task-activity'] });
      void queryClient.invalidateQueries({ queryKey: ['task-operations'] });
      void queryClient.invalidateQueries({ queryKey: ['task-operation'] });
      void queryClient.invalidateQueries({ queryKey: ['task-reviews'] });
      void queryClient.invalidateQueries({ queryKey: ['task-review'] });
      void queryClient.invalidateQueries({ queryKey: ['task-executions'] });
      void queryClient.invalidateQueries({ queryKey: ['executions'] });
      void queryClient.invalidateQueries({ queryKey: ['execution'] });
      void queryClient.invalidateQueries({ queryKey: ['agents'] });
      void queryClient.invalidateQueries({ queryKey: ['architecture'] });
      void queryClient.invalidateQueries({ queryKey: ['project-analyses'] });
      void queryClient.invalidateQueries({ queryKey: ['project-analysis'] });
      void queryClient.invalidateQueries({ queryKey: ['projects'] });
      void queryClient.invalidateQueries({ queryKey: ['memory'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-entries'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-entry'] });
      void queryClient.invalidateQueries({ queryKey: ['documents'] });
      break;
    case 'review.finished':
    case 'review.completed': {
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
      void queryClient.invalidateQueries({ queryKey: ['tasks'] });
      void queryClient.invalidateQueries({ queryKey: ['agents'] });
      const reviewNumber =
        typeof event.payload?.review === 'number' && Number.isInteger(event.payload.review)
          ? event.payload.review
          : null;
      if (event.taskId) {
        void queryClient.invalidateQueries({ queryKey: ['task', event.taskId] });
        void queryClient.invalidateQueries({ queryKey: ['task-reviews', event.taskId] });
        if (reviewNumber !== null) {
          void queryClient.invalidateQueries({
            queryKey: ['task-review', event.taskId, reviewNumber],
          });
        } else {
          void queryClient.invalidateQueries({ queryKey: ['task-review', event.taskId] });
        }
      } else {
        void queryClient.invalidateQueries({ queryKey: ['task-reviews'] });
        void queryClient.invalidateQueries({ queryKey: ['task-review'] });
      }
      if (event.executionId) {
        void queryClient.invalidateQueries({ queryKey: ['execution', event.executionId] });
      }
      break;
    }
    case 'task.created':
    case 'task.state_changed':
    case 'task.updated':
    case 'task.step_started':
    case 'task.step_completed':
    case 'step.completed':
    case 'task.progress':
    case 'task.failed':
    case 'task.completed':
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
      void queryClient.invalidateQueries({ queryKey: ['tasks'] });
      void queryClient.invalidateQueries({ queryKey: ['executions'] });
      void queryClient.invalidateQueries({ queryKey: ['agents'] });
      if (event.taskId) {
        void queryClient.invalidateQueries({ queryKey: ['task', event.taskId] });
        void queryClient.invalidateQueries({ queryKey: ['task-activity', event.taskId] });
        void queryClient.invalidateQueries({ queryKey: ['task-operations', event.taskId] });
        void queryClient.invalidateQueries({ queryKey: ['task-operation', event.taskId] });
        void queryClient.invalidateQueries({ queryKey: ['task-executions', event.taskId] });
        if (event.type === 'task.completed' || event.type === 'task.failed') {
          void queryClient.invalidateQueries({ queryKey: ['task-reviews', event.taskId] });
        }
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
        void queryClient.invalidateQueries({ queryKey: ['task-activity', event.taskId] });
        void queryClient.invalidateQueries({ queryKey: ['task-operations', event.taskId] });
        void queryClient.invalidateQueries({ queryKey: ['task-executions', event.taskId] });
      }
      if (event.executionId) {
        void queryClient.invalidateQueries({ queryKey: ['execution', event.executionId] });
      }
      break;
    case 'memory.note_changed':
    case 'memory.status_changed':
      void queryClient.invalidateQueries({ queryKey: ['memory'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-entries'] });
      void queryClient.invalidateQueries({ queryKey: ['memory-entry'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
      break;
    case 'analysis.state_changed':
      void queryClient.invalidateQueries({ queryKey: ['architecture'] });
      void queryClient.invalidateQueries({ queryKey: ['project-analyses'] });
      void queryClient.invalidateQueries({ queryKey: ['project-analysis'] });
      void queryClient.invalidateQueries({ queryKey: ['projects'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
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
  const [pendingLaunchCode, setPendingLaunchCode] = useState<string | null>(() =>
    apiClient.mode === 'live' && typeof window !== 'undefined'
      ? extractLaunchCodeFromHash(window.location.hash)
      : null,
  );
  const [sessionStatus, setSessionStatus] = useState<SessionStatus>(() =>
    pendingLaunchCode ? 'exchanging' : 'ready',
  );
  const [sessionError, setSessionError] = useState<unknown>(null);
  const [sseState, setSseState] = useState<SseConnectionState>(
    apiClient.mode === 'demo' ? 'demo_static' : 'idle',
  );
  const [sseReconnectAttempt, setSseReconnectAttempt] = useState(0);
  const [isOnline, setIsOnline] = useState<boolean>(() =>
    typeof navigator !== 'undefined' ? navigator.onLine !== false : true,
  );

  const sseClientRef = useRef<SseClient | null>(null);
  const listenersRef = useRef<Set<RealtimeEventListener>>(new Set());
  // Prevents React 19 StrictMode double-effect invocation from re-posting a single-use launch code.
  const exchangedCodeRef = useRef<string | null>(null);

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

  // Exchange one-time `#code=<launchCode>` fragment for the HttpOnly `docgen_session` cookie
  // (docs/api/frontend-integration.md §1) before queries or SSE start.
  useEffect(() => {
    if (apiClient.mode !== 'live' || !pendingLaunchCode) return;
    if (exchangedCodeRef.current === pendingLaunchCode) return;

    exchangedCodeRef.current = pendingLaunchCode;
    stripLaunchCodeFromLocation();

    apiClient
      .createSession(pendingLaunchCode)
      .then(() => {
        setPendingLaunchCode(null);
        setSessionError(null);
        setSessionStatus('ready');
      })
      .catch((error: unknown) => {
        setPendingLaunchCode(null);
        setSessionError(error);
        setSessionStatus('unauthenticated');
      });
  }, [apiClient, pendingLaunchCode]);

  useEffect(() => {
    if (apiClient.mode === 'demo') {
      sseClientRef.current = null;
      setSseState('demo_static');
      setSseReconnectAttempt(0);
      return;
    }
    if (!enableRealtime || sessionStatus !== 'ready') {
      sseClientRef.current = null;
      return;
    }

    let previousState: SseConnectionState = 'idle';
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
        // Per docs/api/frontend-integration.md §5, reload REST state after a dropped stream
        // reconnects so transitions committed during disconnection are never missed.
        if (previousState === 'reconnecting' && nextState === 'connected') {
          handleRealtimeEvent(queryClient, {
            id: 'reconnect-sync',
            type: 'stream.reset',
            timestamp: new Date().toISOString(),
            taskId: null,
            executionId: null,
            payload: {},
          });
        }
        previousState = nextState;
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
  }, [apiClient, enableRealtime, queryClient, sessionStatus, sseEventSourceFactory]);

  const reconnectSse = useCallback(() => {
    sseClientRef.current?.reconnectNow();
  }, []);

  const subscribeRealtimeEvents = useCallback((listener: RealtimeEventListener) => {
    listenersRef.current.add(listener);
    return () => {
      listenersRef.current.delete(listener);
    };
  }, []);

  const endSession = useCallback(async () => {
    if (apiClient.mode === 'live') {
      try {
        await apiClient.deleteSession();
      } catch (error) {
        if (!isApiError(error) || error.kind !== 'UNAUTHORIZED') {
          throw error;
        }
      }
    }
    sseClientRef.current?.stop();
    sseClientRef.current = null;
    setSseState('disconnected');
    setActiveProjectId(null);
    queryClient.clear();
    setSessionStatus('ended');
  }, [apiClient, queryClient]);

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
      sessionStatus,
      sessionError,
      endSession,
    }),
    [
      apiClient,
      activeProjectId,
      sseState,
      sseReconnectAttempt,
      reconnectSse,
      subscribeRealtimeEvents,
      isOnline,
      sessionStatus,
      sessionError,
      endSession,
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
  initialPreferences?: Partial<UiPreferences>;
}

export function AppProviders({
  children,
  config,
  apiClient: providedClient,
  queryClient: providedQueryClient,
  enableRealtime = true,
  sseEventSourceFactory,
  initialPreferences,
}: AppProvidersProps) {
  const [queryClient] = useState(() => providedQueryClient ?? createAppQueryClient());
  const apiClient = useMemo(
    () => providedClient ?? createDocGenClient(config ?? resolveRuntimeConfig()),
    [providedClient, config],
  );

  return (
    <UiPreferencesProvider initialPreferences={initialPreferences}>
      <QueryClientProvider client={queryClient}>
        <WorkspaceStateProvider
          apiClient={apiClient}
          enableRealtime={enableRealtime}
          sseEventSourceFactory={sseEventSourceFactory}
        >
          {children}
        </WorkspaceStateProvider>
      </QueryClientProvider>
    </UiPreferencesProvider>
  );
}

export function useWorkspace(): WorkspaceContextValue {
  const ctx = useContext(WorkspaceContext);
  if (!ctx) {
    throw new Error('useWorkspace must be used within AppProviders.');
  }
  return ctx;
}
