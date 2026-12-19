import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { RealtimeEvent } from '@/types/domain';
import { SseClient, type SseConnectionState } from './sseClient';

class FakeEventSource {
  readonly url: string;
  onopen: ((ev: Event) => void) | null = null;
  onmessage: ((ev: MessageEvent) => void) | null = null;
  onerror: ((ev: Event) => void) | null = null;
  closed = false;
  private readonly listeners = new Map<string, Set<EventListener>>();

  constructor(url: string) {
    this.url = url;
  }

  addEventListener(type: string, listener: EventListener): void {
    const set = this.listeners.get(type) ?? new Set<EventListener>();
    set.add(listener);
    this.listeners.set(type, set);
  }

  removeEventListener(type: string, listener: EventListener): void {
    this.listeners.get(type)?.delete(listener);
  }

  emitOpen(): void {
    this.onopen?.(new Event('open'));
  }

  emitMessage(data: string, lastEventId = ''): void {
    this.onmessage?.(new MessageEvent('message', { data, lastEventId }));
  }

  emitNamedEvent(type: string, data: string, lastEventId = ''): void {
    const listeners = this.listeners.get(type);
    if (!listeners) return;
    const ev = new MessageEvent(type, { data, lastEventId });
    for (const listener of listeners) {
      listener(ev);
    }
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

  it('connects, dispatches unnamed and named OpenAPI SSE events, and deduplicates repeated IDs', () => {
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

    const unnamedPayload = JSON.stringify({
      id: 'evt-100',
      type: 'task.updated',
      timestamp: '2026-12-18T21:40:00Z',
      taskId: 'TSK-042',
      payload: { status: 'APPROVED' },
    });

    // Named SSE frame matching docs/api/openapi.yaml 0.1.0-draft
    const namedPayload = JSON.stringify({
      id: '01JFQ3Z8K2M4N6P8R0S2T4V6X8',
      type: 'task.state_changed',
      timestamp: '2026-12-19T14:10:41Z',
      taskId: '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b',
      executionId: null,
      payload: { from: 'PLANNING', to: 'WAITING_APPROVAL', reason: 'Plan v2 ready' },
    });

    const logPayload = JSON.stringify({
      id: '01JFQ3Z8K2M4N6P8R0S2T4V6X9',
      type: 'execution.log',
      timestamp: '2026-12-19T14:10:45Z',
      taskId: '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b',
      executionId: 'EXE-109',
      payload: { level: 'INFO', message: 'Validated migration V5.' },
    });

    sources[0]?.emitMessage(unnamedPayload);
    sources[0]?.emitMessage(unnamedPayload); // duplicate should be ignored
    sources[0]?.emitMessage('not-json'); // malformed should be ignored
    sources[0]?.emitNamedEvent('task.state_changed', namedPayload, '01JFQ3Z8K2M4N6P8R0S2T4V6X8');
    sources[0]?.emitNamedEvent('execution.log', logPayload, '01JFQ3Z8K2M4N6P8R0S2T4V6X9');
    sources[0]?.emitNamedEvent('execution.log', logPayload, '01JFQ3Z8K2M4N6P8R0S2T4V6X9'); // duplicate

    expect(received).toHaveLength(3);
    expect(received.map((ev) => ev.type)).toEqual([
      'task.updated',
      'task.state_changed',
      'execution.log',
    ]);

    client.stop();
    expect(sources[0]?.closed).toBe(true);
    expect(client.getState()).toBe('disconnected');
  });

  it('reconnects with exponential backoff and supports manual reconnectNow()', () => {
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

    // Manual reconnect cuts short the remaining backoff delay cleanly
    client.reconnectNow();
    expect(sources).toHaveLength(3);

    sources[2]?.emitOpen();
    expect(client.getState()).toBe('connected');
    expect(transitions.at(-1)).toEqual({ state: 'connected', attempt: 0 });

    client.stop();
  });
});
