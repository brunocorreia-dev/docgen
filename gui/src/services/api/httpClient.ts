import type { ZodType, ZodTypeDef } from 'zod';
import { ApiError, classifyHttpStatus } from './errors';

export interface HttpClientOptions {
  baseUrl: string;
  timeoutMs?: number;
  fetchImpl?: typeof fetch;
}

export interface RequestOptions<TResponse> {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  headers?: Record<string, string>;
  signal?: AbortSignal;
  timeoutMs?: number;
  schema?: ZodType<TResponse, ZodTypeDef, unknown>;
}

interface BackendErrorBody {
  code?: string;
  message?: string;
  error?: string;
}

export class HttpClient {
  private readonly baseUrl: string;
  private readonly defaultTimeoutMs: number;
  private readonly fetchImpl: typeof fetch;

  constructor(options: HttpClientOptions) {
    this.baseUrl = options.baseUrl.replace(/\/+$/, '');
    this.defaultTimeoutMs = options.timeoutMs ?? 15_000;
    this.fetchImpl = options.fetchImpl ?? globalThis.fetch.bind(globalThis);
  }

  async request<TResponse>(path: string, options: RequestOptions<TResponse> = {}): Promise<TResponse> {
    if (typeof navigator !== 'undefined' && navigator.onLine === false) {
      throw new ApiError({
        kind: 'OFFLINE',
        message: 'Browser reports no network connectivity.',
        retryable: true,
      });
    }

    const controller = new AbortController();
    const timeoutMs = options.timeoutMs ?? this.defaultTimeoutMs;
    const timeoutHandle = setTimeout(() => controller.abort(new Error('REQUEST_TIMEOUT')), timeoutMs);

    const onExternalAbort = () => controller.abort(options.signal?.reason);
    if (options.signal) {
      if (options.signal.aborted) {
        clearTimeout(timeoutHandle);
        controller.abort(options.signal.reason);
      } else {
        options.signal.addEventListener('abort', onExternalAbort, { once: true });
      }
    }

    const url = `${this.baseUrl}${path.startsWith('/') ? path : `/${path}`}`;
    const headers: Record<string, string> = {
      Accept: 'application/json',
      ...options.headers,
    };

    let body: string | undefined;
    if (options.body !== undefined) {
      headers['Content-Type'] = 'application/json';
      body = JSON.stringify(options.body);
    }

    let response: Response;
    try {
      response = await this.fetchImpl(url, {
        method: options.method ?? 'GET',
        headers,
        body,
        signal: controller.signal,
      });
    } catch (error) {
      clearTimeout(timeoutHandle);
      options.signal?.removeEventListener('abort', onExternalAbort);

      if (options.signal?.aborted) {
        throw error;
      }

      const timedOut = controller.signal.aborted;
      throw new ApiError({
        kind: 'BACKEND_UNAVAILABLE',
        message: timedOut
          ? `Local DocGen backend did not respond within ${timeoutMs}ms.`
          : 'Unable to reach the local DocGen backend.',
        code: timedOut ? 'TIMEOUT' : 'CONNECTION_REFUSED',
        retryable: true,
        cause: error,
      });
    }

    clearTimeout(timeoutHandle);
    options.signal?.removeEventListener('abort', onExternalAbort);

    if (!response.ok) {
      const errorBody = await this.safeParseJson<BackendErrorBody>(response);
      const kind = classifyHttpStatus(response.status);
      const message =
        errorBody?.message ||
        errorBody?.error ||
        `Backend request failed with HTTP ${response.status}.`;
      throw new ApiError({
        kind,
        status: response.status,
        code: errorBody?.code,
        message,
        retryable: kind === 'SERVER_ERROR',
      });
    }

    if (response.status === 204) {
      return undefined as TResponse;
    }

    const rawPayload = await this.safeParseJson<unknown>(response);
    if (options.schema) {
      const parsed = options.schema.safeParse(rawPayload);
      if (!parsed.success) {
        throw new ApiError({
          kind: 'CONTRACT_MISMATCH',
          status: response.status,
          code: 'CONTRACT_VALIDATION_FAILED',
          message: 'Backend response did not match the expected API contract.',
          retryable: false,
          cause: parsed.error,
        });
      }
      return parsed.data;
    }

    return rawPayload as TResponse;
  }

  private async safeParseJson<T>(response: Response): Promise<T | null> {
    try {
      const text = await response.text();
      if (!text) return null;
      return JSON.parse(text) as T;
    } catch {
      return null;
    }
  }
}
