import type { ZodType, ZodTypeDef } from 'zod';
import { ApiError, classifyHttpStatus, type ApiFieldError } from './errors';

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

/**
 * Supports RFC 9457 Problem Details (application/problem+json) from docs/api/openapi.yaml
 * as well as legacy/simple JSON error envelopes.
 */
interface BackendProblemBody {
  title?: string;
  detail?: string | null;
  code?: string;
  traceId?: string | null;
  errors?: Array<{ field?: unknown; message?: unknown }>;
  message?: string;
  error?: string;
}

export function parseRetryAfterMs(
  headerValue: string | null | undefined,
  nowMs: number = Date.now(),
): number | undefined {
  if (!headerValue) {
    return undefined;
  }
  const trimmed = headerValue.trim();
  if (!trimmed) {
    return undefined;
  }
  if (/^\d+(\.\d+)?$/.test(trimmed)) {
    const seconds = Number(trimmed);
    return Number.isFinite(seconds) && seconds >= 0 ? Math.round(seconds * 1_000) : undefined;
  }
  const parsedDate = Date.parse(trimmed);
  if (Number.isFinite(parsedDate)) {
    return Math.max(0, parsedDate - nowMs);
  }
  return undefined;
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
      Accept: 'application/json, application/problem+json',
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
        credentials: 'same-origin',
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
      const problem = await this.safeParseJson<BackendProblemBody>(response);
      const kind = classifyHttpStatus(response.status);
      const retryAfterMs = parseRetryAfterMs(response.headers?.get?.('retry-after'));
      const message =
        problem?.detail ||
        problem?.message ||
        problem?.title ||
        problem?.error ||
        `Backend request failed with HTTP ${response.status}.`;

      const fieldErrors: ApiFieldError[] = Array.isArray(problem?.errors)
        ? problem.errors
            .filter(
              (item): item is { field: string; message: string } =>
                typeof item?.field === 'string' && typeof item?.message === 'string',
            )
            .map((item) => ({ field: item.field, message: item.message }))
        : [];

      throw new ApiError({
        kind,
        status: response.status,
        code: problem?.code,
        traceId: typeof problem?.traceId === 'string' ? problem.traceId : undefined,
        fieldErrors,
        message,
        retryAfterMs,
        retryable:
          kind === 'BACKEND_UNAVAILABLE' ||
          kind === 'SERVER_ERROR' ||
          kind === 'DEPENDENCY_UNAVAILABLE' ||
          kind === 'RATE_LIMITED',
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
