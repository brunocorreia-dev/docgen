import { RealtimeEventSchema, type RealtimeEvent } from '@/types/domain';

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
  maxSeenIds?: number;
  baseReconnectDelayMs?: number;
  maxReconnectDelayMs?: number;
  eventSourceFactory?: (url: string) => EventSource;
  onEvent: (event: RealtimeEvent) => void;
  onStateChange?: (state: SseConnectionState, attempt: number) => void;
}

/**
 * Resilient Server-Sent Events client with exponential backoff reconnection
 * and bounded event-id deduplication. Never simulates synthetic realtime events.
 */
export class SseClient {
  private readonly url: string;
  private readonly maxSeenIds: number;
  private readonly baseReconnectDelayMs: number;
  private readonly maxReconnectDelayMs: number;
  private readonly eventSourceFactory: (url: string) => EventSource;
  private readonly onEvent: (event: RealtimeEvent) => void;
  private readonly onStateChange?: (state: SseConnectionState, attempt: number) => void;

  private source: EventSource | null = null;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private attempt = 0;
  private stopped = true;
  private state: SseConnectionState = 'idle';
  private readonly seenIds = new Set<string>();
  private readonly seenQueue: string[] = [];

  constructor(options: SseClientOptions) {
    this.url = options.url;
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

    eventSource.onerror = () => {
      if (this.stopped) return;
      this.closeSource();
      this.scheduleReconnect();
    };
  }

  private handleRawMessage(rawData: unknown, lastEventId?: string): void {
    if (typeof rawData !== 'string' || !rawData.trim()) {
      return;
    }

    let parsedJson: unknown;
    try {
      parsedJson = JSON.parse(rawData);
    } catch {
      return;
    }

    const candidate =
      typeof parsedJson === 'object' && parsedJson !== null && lastEventId && !('id' in parsedJson)
        ? { ...(parsedJson as Record<string, unknown>), id: lastEventId }
        : parsedJson;

    const validated = RealtimeEventSchema.safeParse(candidate);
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
