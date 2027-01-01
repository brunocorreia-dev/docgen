import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { createDemoDocGenClient } from '@/services/mocks/demoClient';
import { renderWithProviders } from '@/test/renderWithProviders';
import {
  markAllSessionNotificationsRead,
  notificationFromRealtimeEvent,
  upsertSessionNotification,
  type SessionNotification,
} from './notificationStore';
import { NotificationCenter } from './NotificationCenter';

const DEMO_CONFIG = {
  dataMode: 'demo' as const,
  baseUrl: 'http://127.0.0.1:8080',
  requestTimeoutMs: 10000,
};

describe('notificationStore & NotificationCenter', () => {
  it('deduplicates notifications across SSE reconnects and never leaks raw payloads', () => {
    const event = {
      id: 'evt-42',
      type: 'task.state_changed',
      timestamp: '2026-12-29T12:00:00Z',
      taskId: 'task-1',
      executionId: null,
      payload: {
        status: 'WAITING_APPROVAL',
        rawDiff: 'should-never-appear-in-notification',
      },
    };

    const first = notificationFromRealtimeEvent(event, 'en-US');
    expect(first).not.toBeNull();
    expect(first?.kind).toBe('approval');
    expect(first?.detail).not.toContain('should-never-appear');

    let items: SessionNotification[] = [];
    items = upsertSessionNotification(items, first!);
    items = markAllSessionNotificationsRead(items);
    // Re-receiving the same event key must not duplicate or reset read state.
    items = upsertSessionNotification(items, first!);
    expect(items).toHaveLength(1);
    expect(items[0]?.read).toBe(true);
  });

  it('renders session-only disclaimer and triggers mark-all-read and clear-all actions locally', async () => {
    const user = userEvent.setup();
    const onMarkRead = vi.fn();
    const onMarkAllRead = vi.fn();
    const onClearAll = vi.fn();
    const client = createDemoDocGenClient(DEMO_CONFIG);

    const sample: SessionNotification = {
      id: 'n-1',
      dedupeKey: 'k-1',
      kind: 'approval',
      title: 'Task waiting for human approval',
      detail: 'Update API schema',
      targetPath: '/tasks/task-1',
      timestamp: '2026-12-29T12:00:00Z',
      read: false,
    };

    renderWithProviders(
      <NotificationCenter
        open
        onOpenChange={() => {}}
        notifications={[sample]}
        onMarkRead={onMarkRead}
        onMarkAllRead={onMarkAllRead}
        onClearAll={onClearAll}
      />,
      { apiClient: client },
    );

    expect(
      screen.getByText(/Local to this browser session only/i),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Mark all read/i }));
    expect(onMarkAllRead).toHaveBeenCalledTimes(1);

    await user.click(screen.getByRole('button', { name: /Clear session list/i }));
    expect(onClearAll).toHaveBeenCalledTimes(1);
  });
});
