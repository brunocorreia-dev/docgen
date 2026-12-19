import {
  KNOWN_REALTIME_EVENT_TYPES,
  RealtimeEventSchema,
  type RealtimeEvent,
} from '@/types/domain';

export type SseConnectionState =
  | 'idle'
  | 'connecting'
  | 'connected'
  | 'reconnecting'
  | 'disconnected'
  | 'unavailable'
  | 'demo_static';

export interface SseClientOptions {
  url: string;
  eventTypes?: readonly string[];
  maxSeenIds?: number;
  baseReconnectDelayMs?: number;
  maxReconnectDelayMs?: number;
  eventSourceFactory?: (url: string) => EventSource;
  onEvent: (event: RealtimeEvent) => void;
  onStateChange?: (state: SseConnectionState, attempt: number) => void;
}

/**
 * Resilient Server-Sent Events client aligned with DocGen's local API SSE contract
 * (docs/api/frontend-integration.md §5):
 * - Subscribes to both unnamed `message` frames and named SSE events (`event: task.state_changed`,
 *   `event: execution.log`, `event: stream.reset`, etc.).
 * - Reconnects with bounded exponential backoff and supports manual `reconnectNow()`.
 * - Deduplicates replayed frames by monotonic event `id` using a bounded ring buffer.
 * - Never fabricates synthetic activity when disconnected or in demo mode.
 */
export class SseClient {
  private readonly url: string;
  private readonly eventTypes: readonly string[];
  private readonly maxSeenIds: number;
  private readonly baseReconnectDelayMs: number;
  private readonly maxReconnectDelayMs: number;
  private readonly eventSourceFactory: (url: string) => EventSource;
  private readonly onEvent: (event: RealtimeEvent) => void;
  private readonly onStateChange?: (state: SseConnectionState, attempt: number) => void;

  private source: EventSource | null = null;
  private namedListeners: Array<{ type: string; listener: EventListener }> = [];
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private attempt = 0;
  private stopped = true;
  private state: SseConnectionState = 'idle';
  private readonly seenIds = new Set<string>();
  private readonly seenQueue: string[] = [];

  constructor(options: SseClientOptions) {
    this.url = options.url;
    this.eventTypes = options.eventTypes ?? KNOWN_REALTIME_EVENT_TYPES;
    this.maxSeenIds = options.maxSeenIds ?? 500;
    this.baseReconnectDelayMs = options.baseReconnectDelayMs ?? 1_000;
    this.maxReconnectDelayMs = options.maxReconnectDelayMs ?? 30_000;
    this.eventSourceFactory =
      options.eventSourceFactory ?? ((targetUrl) => new EventSource(targetUrl));
    this.onEvent = options.onEvent;
    this.onStateChange = options.onStateChange;
  }

  getState(): SseConnectionState {
    return this.state;
  }

  start(): void {
    if (!this.stopped) {
      return;
    }
    if (typeof EventSource === 'undefined' && !this.eventSourceFactory) {
      this.transition('unavailable');
      return;
    }
    this.stopped = false;
    this.attempt = 0;
    this.open('connecting');
  }

  /**
   * Cancels any pending backoff timer and immediately attempts a fresh stream connection.
   */
  reconnectNow(): void {
    this.clearReconnectTimer();
    this.stopped = false;
    this.attempt = 0;
    this.open('reconnecting');
  }

  stop(): void {
    this.stopped = true;
    this.clearReconnectTimer();
    this.closeSource();
    this.transition('disconnected');
  }

  private open(initialState: 'connecting' | 'reconnecting'): void {
    this.closeSource();
    this.transition(initialState);

    let eventSource: EventSource;
    try {
      eventSource = this.eventSourceFactory(this.url);
    } catch {
      this.scheduleReconnect();
      return;
    }

    this.source = eventSource;

    eventSource.onopen = () => {
      if (this.stopped) return;
      this.attempt = 0;
      this.transition('connected');
    };

    eventSource.onmessage = (messageEvent) => {
      if (this.stopped) return;
      this.handleRawMessage(messageEvent.data, messageEvent.lastEventId);
    };

    // Named SSE events (`event: task.state_changed`, `event: execution.log`, etc.) do not
    // trigger `onmessage` in the browser EventSource specification; register explicit listeners.
    if (typeof eventSource.addEventListener === 'function') {
      for (const eventType of this.eventTypes) {
        const listener: EventListener = (rawEvent) => {
          if (this.stopped) return;
          const messageEvent = rawEvent as MessageEvent;
          this.handleRawMessage(messageEvent.data, messageEvent.lastEventId, eventType);
        };
        eventSource.addEventListener(eventType, listener);
        this.namedListeners.push({ type: eventType, listener });
      }
    }

    eventSource.onerror = () => {
      if (this.stopped) return;
      this.closeSource();
      this.scheduleReconnect();
    };
  }

  private handleRawMessage(rawData: unknown, lastEventId?: string, namedEventType?: string): void {
    if (typeof rawData !== 'string' || !rawData.trim()) {
      return;
    }

    let parsedJson: unknown;
    try {
      parsedJson = JSON.parse(rawData);
    } catch {
      return;
    }

    if (typeof parsedJson !== 'object' || parsedJson === null) {
      return;
    }

    const record = { ...(parsedJson as Record<string, unknown>) };
    if (lastEventId && !record.id) {
      record.id = lastEventId;
    }
    if (namedEventType && !record.type) {
      record.type = namedEventType;
    }

    const validated = RealtimeEventSchema.safeParse(record);
    if (!validated.success) {
      return;
    }

    const event = validated.data;
    if (this.isDuplicate(event.id)) {
      return;
    }

    this.recordSeen(event.id);
    this.onEvent(event);
  }

  private isDuplicate(eventId: string): boolean {
    return this.seenIds.has(eventId);
  }

  private recordSeen(eventId: string): void {
    this.seenIds.add(eventId);
    this.seenQueue.push(eventId);
    if (this.seenQueue.length > this.maxSeenIds) {
      const oldest = this.seenQueue.shift();
      if (oldest) {
        this.seenIds.delete(oldest);
      }
    }
  }

  private scheduleReconnect(): void {
    if (this.stopped) return;
    this.clearReconnectTimer();
    this.attempt += 1;
    const delayMs = Math.min(
      this.baseReconnectDelayMs * 2 ** (this.attempt - 1),
      this.maxReconnectDelayMs,
    );
    this.transition('reconnecting');
    this.reconnectTimer = setTimeout(() => {
      if (!this.stopped) {
        this.open('reconnecting');
      }
    }, delayMs);
  }

  private clearReconnectTimer(): void {
    if (this.reconnectTimer !== null) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
  }

  private closeSource(): void {
    if (this.source) {
      if (typeof this.source.removeEventListener === 'function') {
        for (const { type, listener } of this.namedListeners) {
          this.source.removeEventListener(type, listener);
        }
      }
      this.namedListeners = [];
      this.source.onopen = null;
      this.source.onmessage = null;
      this.source.onerror = null;
      this.source.close();
      this.source = null;
    }
  }

  private transition(next: SseConnectionState): void {
    this.state = next;
    this.onStateChange?.(next, this.attempt);
  }
}
