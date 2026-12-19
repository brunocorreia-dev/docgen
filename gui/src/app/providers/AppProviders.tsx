import {
  QueryClient,
  QueryClientProvider,
  useQueryClient,
} from '@tanstack/react-query';
import {
  createContext,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import { resolveRuntimeConfig, type ApiRuntimeConfig } from '@/services/api/config';
import { createDocGenClient, type DocGenApiClient } from '@/services/api/docgenClient';
import { isApiError } from '@/services/api/errors';
import { SseClient, type SseConnectionState } from '@/services/events/sseClient';
import type { DataMode, RealtimeEvent } from '@/types/domain';

export interface WorkspaceContextValue {
  apiClient: DocGenApiClient;
  dataMode: DataMode;
  baseUrl: string;
  activeProjectId: string | null;
  setActiveProjectId: (projectId: string | null) => void;
  sseState: SseConnectionState;
  sseReconnectAttempt: number;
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

function handleRealtimeEvent(queryClient: QueryClient, event: RealtimeEvent): void {
  switch (event.type) {
    case 'task.created':
    case 'task.updated':
    case 'step.completed':
    case 'review.completed':
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
      void queryClient.invalidateQueries({ queryKey: ['tasks'] });
      if (event.taskId) {
        void queryClient.invalidateQueries({ queryKey: ['task', event.taskId] });
      }
      break;
    case 'execution.started':
    case 'execution.progress':
    case 'agent.activity':
    case 'execution.failed':
    case 'execution.completed':
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
      if (event.taskId) {
        void queryClient.invalidateQueries({ queryKey: ['task', event.taskId] });
      }
      break;
  }
}

interface WorkspaceStateProviderProps {
  apiClient: DocGenApiClient;
  enableRealtime: boolean;
  children: ReactNode;
}

function WorkspaceStateProvider({
  apiClient,
  enableRealtime,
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
      setSseState('demo_static');
      setSseReconnectAttempt(0);
      return;
    }
    if (!enableRealtime) {
      return;
    }

    const sseClient = new SseClient({
      url: `${apiClient.baseUrl}/api/v1/events`,
      onEvent: (event) => handleRealtimeEvent(queryClient, event),
      onStateChange: (nextState, attempt) => {
        setSseState(nextState);
        setSseReconnectAttempt(attempt);
      },
    });
    sseClient.start();
    return () => {
      sseClient.stop();
    };
  }, [apiClient, enableRealtime, queryClient]);

  const value = useMemo<WorkspaceContextValue>(
    () => ({
      apiClient,
      dataMode: apiClient.mode,
      baseUrl: apiClient.baseUrl,
      activeProjectId,
      setActiveProjectId,
      sseState,
      sseReconnectAttempt,
      isOnline,
    }),
    [apiClient, activeProjectId, sseState, sseReconnectAttempt, isOnline],
  );

  return <WorkspaceContext.Provider value={value}>{children}</WorkspaceContext.Provider>;
}

export interface AppProvidersProps {
  children: ReactNode;
  config?: ApiRuntimeConfig;
  apiClient?: DocGenApiClient;
  queryClient?: QueryClient;
  enableRealtime?: boolean;
}

export function AppProviders({
  children,
  config,
  apiClient: providedClient,
  queryClient: providedQueryClient,
  enableRealtime = true,
}: AppProvidersProps) {
  const [queryClient] = useState(() => providedQueryClient ?? createAppQueryClient());
  const apiClient = useMemo(
    () => providedClient ?? createDocGenClient(config ?? resolveRuntimeConfig()),
    [providedClient, config],
  );

  return (
    <QueryClientProvider client={queryClient}>
      <WorkspaceStateProvider apiClient={apiClient} enableRealtime={enableRealtime}>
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
