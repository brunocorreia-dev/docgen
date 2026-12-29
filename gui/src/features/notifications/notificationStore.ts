import type { LocalePreference } from '@/preferences/uiPreferences';
import type { RealtimeEvent, TaskSummary } from '@/types/domain';

export type NotificationKind =
  | 'approval'
  | 'task'
  | 'execution'
  | 'review'
  | 'analysis'
  | 'memory'
  | 'system';

export interface SessionNotification {
  id: string;
  dedupeKey: string;
  kind: NotificationKind;
  title: string;
  detail: string;
  targetPath: string;
  timestamp: string;
  read: boolean;
}

const MAX_SESSION_NOTIFICATIONS = 40;

/**
 * Pure session-only notification reducer.
 * Deduplicates entries by `dedupeKey` so SSE reconnects never multiply alerts,
 * and caps total items in memory without persisting to browser storage.
 */
export function upsertSessionNotification(
  existing: SessionNotification[],
  incoming: SessionNotification,
): SessionNotification[] {
  const matchIndex = existing.findIndex((item) => item.dedupeKey === incoming.dedupeKey);
  const current = matchIndex !== -1 ? existing[matchIndex] : undefined;
  if (current) {
    // Preserve read state if already acknowledged for the same event/state key.
    const updated: SessionNotification = {
      ...incoming,
      read: current.read,
    };
    const next = [...existing];
    next[matchIndex] = updated;
    return next;
  }
  return [incoming, ...existing].slice(0, MAX_SESSION_NOTIFICATIONS);
}

export function markAllSessionNotificationsRead(
  items: SessionNotification[],
): SessionNotification[] {
  return items.map((item) => (item.read ? item : { ...item, read: true }));
}

export function markSessionNotificationRead(
  items: SessionNotification[],
  id: string,
): SessionNotification[] {
  return items.map((item) => (item.id === id ? { ...item, read: true } : item));
}

export function notificationFromPendingTask(
  task: TaskSummary,
  locale: LocalePreference,
): SessionNotification {
  const isPt = locale === 'pt-BR';
  return {
    id: `pending-task:${task.id}`,
    dedupeKey: `pending-task:${task.id}:${task.status}`,
    kind: 'approval',
    title: isPt ? 'Tarefa aguardando aprovação humana' : 'Task waiting for human approval',
    detail: task.title,
    targetPath: `/tasks/${task.id}`,
    timestamp: task.updatedAt,
    read: false,
  };
}

/**
 * Converts a realtime SSE event into a sanitized session notification.
 * Excludes raw logs, diffs, prompts, paths, or arbitrary payload bodies.
 */
export function notificationFromRealtimeEvent(
  event: RealtimeEvent,
  locale: LocalePreference,
): SessionNotification | null {
  const isPt = locale === 'pt-BR';
  const taskPath = event.taskId ? `/tasks/${event.taskId}` : '/tasks';
  const execPath = event.executionId ? `/executions/${event.executionId}` : '/executions';

  switch (event.type) {
    case 'task.state_changed': {
      const nextState = typeof event.payload?.status === 'string' ? event.payload.status : '';
      const isApproval = nextState === 'WAITING_APPROVAL';
      return {
        id: `sse:${event.id}`,
        dedupeKey: `sse:${event.type}:${event.taskId ?? 'none'}:${nextState}:${event.id}`,
        kind: isApproval ? 'approval' : 'task',
        title: isApproval
          ? isPt
            ? 'Aprovação humana solicitada'
            : 'Human approval requested'
          : isPt
            ? 'Estado de tarefa atualizado'
            : 'Task state updated',
        detail: nextState
          ? isPt
            ? `Novo estado: ${nextState}`
            : `New state: ${nextState}`
          : isPt
            ? 'Atualização recebida via SSE.'
            : 'Update received via SSE.',
        targetPath: taskPath,
        timestamp: event.timestamp,
        read: false,
      };
    }
    case 'task.completed':
      return {
        id: `sse:${event.id}`,
        dedupeKey: `sse:${event.type}:${event.taskId ?? event.id}`,
        kind: 'task',
        title: isPt ? 'Tarefa concluída' : 'Task completed',
        detail: isPt ? 'A tarefa finalizou com sucesso.' : 'The task finished successfully.',
        targetPath: taskPath,
        timestamp: event.timestamp,
        read: false,
      };
    case 'task.failed':
      return {
        id: `sse:${event.id}`,
        dedupeKey: `sse:${event.type}:${event.taskId ?? event.id}`,
        kind: 'task',
        title: isPt ? 'Falha na tarefa' : 'Task failed',
        detail: isPt
          ? 'Abra os detalhes da tarefa para diagnóstico e recuperação.'
          : 'Open task details for diagnosis and recovery.',
        targetPath: taskPath,
        timestamp: event.timestamp,
        read: false,
      };
    case 'execution.failed':
    case 'execution.completed':
      return {
        id: `sse:${event.id}`,
        dedupeKey: `sse:${event.type}:${event.executionId ?? event.id}`,
        kind: 'execution',
        title:
          event.type === 'execution.failed'
            ? isPt
              ? 'Execução falhou'
              : 'Execution failed'
            : isPt
              ? 'Execução concluída'
              : 'Execution completed',
        detail: isPt ? 'Clique para inspecionar a execução.' : 'Click to inspect execution details.',
        targetPath: execPath,
        timestamp: event.timestamp,
        read: false,
      };
    case 'review.finished':
    case 'review.completed':
      return {
        id: `sse:${event.id}`,
        dedupeKey: `sse:${event.type}:${event.taskId ?? event.id}`,
        kind: 'review',
        title: isPt ? 'Revisão técnica finalizada' : 'Technical review finished',
        detail: isPt
          ? 'O veredito calculado pelo backend está disponível.'
          : 'Backend-computed review verdict is available.',
        targetPath: event.taskId ? taskPath : '/reviews',
        timestamp: event.timestamp,
        read: false,
      };
    case 'analysis.state_changed':
      return {
        id: `sse:${event.id}`,
        dedupeKey: `sse:${event.type}:${event.projectId ?? 'none'}:${event.id}`,
        kind: 'analysis',
        title: isPt ? 'Análise arquitetural atualizada' : 'Architectural analysis updated',
        detail: isPt
          ? 'Verifique a tela de Arquitetura para os resultados mais recentes.'
          : 'Check the Architecture view for the latest results.',
        targetPath: '/architecture',
        timestamp: event.timestamp,
        read: false,
      };
    case 'memory.note_changed':
    case 'memory.status_changed':
      return {
        id: `sse:${event.id}`,
        dedupeKey: `sse:${event.type}:${event.id}`,
        kind: 'memory',
        title: isPt ? 'Memória persistente atualizada' : 'Persistent memory updated',
        detail: isPt
          ? 'Notas ou status do vault foram sincronizados.'
          : 'Notes or vault status synchronized.',
        targetPath: '/memory',
        timestamp: event.timestamp,
        read: false,
      };
    case 'stream.reset':
      return {
        id: `sse:${event.id}`,
        dedupeKey: `sse:stream.reset:${event.timestamp}`,
        kind: 'system',
        title: isPt ? 'Stream SSE resincronizado' : 'SSE stream resynchronized',
        detail: isPt
          ? 'O estado REST foi recarregado após reconexão.'
          : 'REST state was reloaded after reconnection.',
        targetPath: '/diagnostics',
        timestamp: event.timestamp,
        read: false,
      };
    default:
      return null;
  }
}
