import { useRef } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import { isApiError } from '@/services/api/errors';
import type {
  CreateTaskInput,
  TaskActionInput,
  TaskApprovalDecisionInput,
  TaskFilterParams,
  TaskRejectionInput,
} from '@/types/domain';

export type TaskLifecycleAction = 'approve' | 'reject' | 'cancel' | 'resume';

export function useTasks(filters: TaskFilterParams) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: [
      'tasks',
      apiClient.mode,
      apiClient.baseUrl,
      filters.projectId ?? null,
      filters.status ?? 'ALL',
      filters.query ?? '',
    ],
    queryFn: ({ signal }) => apiClient.listTasks(filters, signal),
  });
}

export function useCreateTask() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (input: CreateTaskInput) => apiClient.createTask(input),
    onSuccess: (envelope) => {
      queryClient.setQueryData(
        ['task', envelope.data.id, apiClient.mode, apiClient.baseUrl],
        envelope,
      );
      void queryClient.invalidateQueries({ queryKey: ['tasks'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
      void queryClient.invalidateQueries({ queryKey: ['agents'] });
    },
  });
}

export function useTaskDetail(taskId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['task', taskId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getTask(taskId!, signal),
    enabled: Boolean(taskId),
  });
}

/**
 * Loads the persisted agent & tool activity log for a task (`GET /api/v1/tasks/{taskId}/activity`).
 * Automatically re-fetches when SSE delivers `agent.activity` or `tool.result` for this task.
 */
export function useTaskActivity(taskId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['task-activity', taskId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.listTaskActivity(taskId!, { limit: 200 }, signal),
    enabled: Boolean(taskId),
  });
}

/**
 * Loads the operations list for a task (`GET /api/v1/tasks/{taskId}/operations`).
 */
export function useTaskOperations(taskId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['task-operations', taskId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.listTaskOperations(taskId!, signal),
    enabled: Boolean(taskId),
  });
}

/**
 * Loads a single operation with diffs/output/correction (`GET /api/v1/tasks/{taskId}/operations/{number}`).
 * Disabled unless both `taskId` and a valid positive integer `operationNumber` are provided.
 * Uses `gcTime: 0` because diffs may contain raw unredacted repository contents (docs/api/CHANGELOG.md 0.6.0).
 */
export function useTaskOperationDetail(
  taskId: string | undefined,
  operationNumber: number | null,
) {
  const { apiClient } = useWorkspace();
  const validNumber =
    operationNumber !== null && Number.isInteger(operationNumber) && operationNumber >= 1;

  return useQuery({
    queryKey: ['task-operation', taskId, operationNumber, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getTaskOperation(taskId!, operationNumber!, signal),
    enabled: Boolean(taskId) && validNumber,
    gcTime: 0,
    retry: false,
  });
}

export type TaskActionPayload =
  | { action: 'approve'; taskId: string; input: TaskApprovalDecisionInput }
  | { action: 'reject'; taskId: string; input: TaskRejectionInput }
  | { action: 'cancel' | 'resume' | 'replan' | 'debug'; taskId?: string; input?: TaskActionInput };

export function useTaskExecutions(taskId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['task-executions', taskId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.listTaskExecutions(taskId!, signal),
    enabled: Boolean(taskId),
  });
}

/**
 * Starts execution of an approved task plan (`POST /api/v1/tasks/{taskId}/execute`).
 * Accepts an explicit `overrideTaskId` so confirmed dialogs always target the verified task.
 */
export function useExecuteTask(taskId: string) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();
  const envelopeConnectionRef = useRef(new WeakMap<object, { mode: string; baseUrl: string }>());

  return useMutation({
    mutationFn: async (overrideTaskId?: string) => {
      const capturedClient = apiClient;
      const envelope = await capturedClient.executeTask(overrideTaskId ?? taskId);
      envelopeConnectionRef.current.set(envelope, {
        mode: capturedClient.mode,
        baseUrl: capturedClient.baseUrl,
      });
      return envelope;
    },
    onSuccess: (envelope, overrideTaskId) => {
      const targetId = overrideTaskId ?? taskId;
      const conn = envelopeConnectionRef.current.get(envelope) ?? {
        mode: apiClient.mode,
        baseUrl: apiClient.baseUrl,
      };
      queryClient.setQueryData(['execution', envelope.data.id, conn.mode, conn.baseUrl], envelope);
      void queryClient.invalidateQueries({ queryKey: ['task', targetId, conn.mode, conn.baseUrl] });
      void queryClient.invalidateQueries({ queryKey: ['tasks', conn.mode, conn.baseUrl] });
      void queryClient.invalidateQueries({
        queryKey: ['task-executions', targetId, conn.mode, conn.baseUrl],
      });
      void queryClient.invalidateQueries({ queryKey: ['executions', conn.mode, conn.baseUrl] });
      void queryClient.invalidateQueries({
        queryKey: ['task-operations', targetId, conn.mode, conn.baseUrl],
      });
      void queryClient.invalidateQueries({ queryKey: ['overview', conn.mode, conn.baseUrl] });
      void queryClient.invalidateQueries({ queryKey: ['agents', conn.mode, conn.baseUrl] });
    },
    onError: (error, overrideTaskId) => {
      const targetId = overrideTaskId ?? taskId;
      if (isApiError(error) && error.kind === 'CONFLICT' && error.code === 'INVALID_STATE') {
        void queryClient.invalidateQueries({ queryKey: ['task', targetId] });
        void queryClient.invalidateQueries({ queryKey: ['tasks'] });
      }
    },
  });
}

/**
 * Executes a human-confirmed task lifecycle transition (approve, reject, cancel, resume,
 * replan, or debug) and updates cached task, task list, operation, and overview queries atomically.
 *
 * Per docs/api/frontend-integration.md §4: on 409 `INVALID_STATE` or `APPROVAL_OUTDATED`,
 * refreshes task state, plan, and pending operation automatically so the user sees the latest Backend truth.
 */
export function useTaskAction(taskId: string) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();
  const envelopeConnectionRef = useRef(new WeakMap<object, { mode: string; baseUrl: string }>());

  return useMutation({
    mutationFn: async (payload: TaskActionPayload) => {
      const capturedClient = apiClient;
      const targetId = payload.taskId ?? taskId;
      let envelope;
      switch (payload.action) {
        case 'approve':
          envelope = await capturedClient.approveTask(targetId, payload.input);
          break;
        case 'reject':
          envelope = await capturedClient.rejectTask(targetId, payload.input);
          break;
        case 'cancel':
          envelope = await capturedClient.cancelTask(targetId, payload.input);
          break;
        case 'resume':
          envelope = await capturedClient.resumeTask(targetId, payload.input);
          break;
        case 'replan':
          envelope = await capturedClient.replanTask(targetId);
          break;
        case 'debug':
          envelope = await capturedClient.debugTask(targetId);
          break;
      }
      envelopeConnectionRef.current.set(envelope, {
        mode: capturedClient.mode,
        baseUrl: capturedClient.baseUrl,
      });
      return envelope;
    },
    onSuccess: (envelope, payload) => {
      const targetId = payload.taskId ?? taskId;
      const conn = envelopeConnectionRef.current.get(envelope) ?? {
        mode: apiClient.mode,
        baseUrl: apiClient.baseUrl,
      };
      queryClient.setQueryData(['task', targetId, conn.mode, conn.baseUrl], envelope);
      void queryClient.invalidateQueries({ queryKey: ['tasks', conn.mode, conn.baseUrl] });
      void queryClient.invalidateQueries({ queryKey: ['task', targetId, conn.mode, conn.baseUrl] });
      void queryClient.invalidateQueries({
        queryKey: ['task-activity', targetId, conn.mode, conn.baseUrl],
      });
      void queryClient.invalidateQueries({
        queryKey: ['task-operations', targetId, conn.mode, conn.baseUrl],
      });
      void queryClient.invalidateQueries({
        queryKey: ['task-operation', targetId, conn.mode, conn.baseUrl],
      });
      void queryClient.invalidateQueries({
        queryKey: ['task-executions', targetId, conn.mode, conn.baseUrl],
      });
      void queryClient.invalidateQueries({ queryKey: ['executions', conn.mode, conn.baseUrl] });
      void queryClient.invalidateQueries({ queryKey: ['overview', conn.mode, conn.baseUrl] });
      void queryClient.invalidateQueries({ queryKey: ['agents', conn.mode, conn.baseUrl] });
    },
    onError: (error, payload) => {
      const targetId = payload.taskId ?? taskId;
      if (
        isApiError(error) &&
        error.kind === 'CONFLICT' &&
        (error.code === 'INVALID_STATE' || error.code === 'APPROVAL_OUTDATED')
      ) {
        void queryClient.invalidateQueries({ queryKey: ['task', targetId] });
        void queryClient.invalidateQueries({ queryKey: ['tasks'] });
        void queryClient.invalidateQueries({ queryKey: ['task-operations', targetId] });
        void queryClient.invalidateQueries({ queryKey: ['task-operation', targetId] });
      }
    },
  });
}
