import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { RealtimeEvent } from '@/types/domain';
import { SseClient, type SseConnectionState } from './sseClient';

class FakeEventSource {
  readonly url: string;
  onopen: ((ev: Event) => void) | null = null;
  onmessage: ((ev: MessageEvent) => void) | null = null;
  onerror: ((ev: Event) => void) | null = null;
  closed = false;

  constructor(url: string) {
    this.url = url;
  }

  emitOpen(): void {
    this.onopen?.(new Event('open'));
  }

  emitMessage(data: string, lastEventId = ''): void {
    this.onmessage?.(new MessageEvent('message', { data, lastEventId }));
  }

  emitError(): void {
    this.onerror?.(new Event('error'));
  }

  close(): void {
    this.closed = true;
  }
}

describe('SseClient', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('connects, dispatches validated events, and deduplicates repeated event IDs', () => {
    const sources: FakeEventSource[] = [];
    const received: RealtimeEvent[] = [];
    const states: SseConnectionState[] = [];

    const client = new SseClient({
      url: 'http://127.0.0.1:8080/api/v1/events',
      eventSourceFactory: (url) => {
        const instance = new FakeEventSource(url);
        sources.push(instance);
        return instance as unknown as EventSource;
      },
      onEvent: (event) => received.push(event),
      onStateChange: (state) => states.push(state),
    });

    client.start();
    expect(sources).toHaveLength(1);
    sources[0]?.emitOpen();
    expect(states).toEqual(['connecting', 'connected']);

    const payload = JSON.stringify({
      id: 'evt-100',
      type: 'task.updated',
      timestamp: '2026-12-18T21:40:00Z',
      taskId: 'TSK-042',
      payload: { status: 'APPROVED' },
    });

    sources[0]?.emitMessage(payload);
    sources[0]?.emitMessage(payload); // duplicate should be ignored
    sources[0]?.emitMessage('not-json'); // malformed should be ignored

    expect(received).toHaveLength(1);
    expect(received[0]?.id).toBe('evt-100');
    expect(received[0]?.type).toBe('task.updated');

    client.stop();
    expect(sources[0]?.closed).toBe(true);
    expect(client.getState()).toBe('disconnected');
  });

  it('reconnects with exponential backoff after stream errors', () => {
    const sources: FakeEventSource[] = [];
    const transitions: Array<{ state: SseConnectionState; attempt: number }> = [];

    const client = new SseClient({
      url: 'http://127.0.0.1:8080/api/v1/events',
      baseReconnectDelayMs: 1_000,
      maxReconnectDelayMs: 4_000,
      eventSourceFactory: (url) => {
        const instance = new FakeEventSource(url);
        sources.push(instance);
        return instance as unknown as EventSource;
      },
      onEvent: () => undefined,
      onStateChange: (state, attempt) => transitions.push({ state, attempt }),
    });

    client.start();
    sources[0]?.emitError();
    expect(client.getState()).toBe('reconnecting');
    expect(sources).toHaveLength(1);

    vi.advanceTimersByTime(1_000);
    expect(sources).toHaveLength(2);

    sources[1]?.emitError();
    vi.advanceTimersByTime(1_999);
    expect(sources).toHaveLength(2);

    vi.advanceTimersByTime(1);
    expect(sources).toHaveLength(3);

    sources[2]?.emitOpen();
    expect(client.getState()).toBe('connected');
    expect(transitions.at(-1)).toEqual({ state: 'connected', attempt: 0 });

    client.stop();
  });
});
