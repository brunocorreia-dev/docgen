export type ApiErrorKind =
  | 'BACKEND_UNAVAILABLE'
  | 'OFFLINE'
  | 'UNAUTHORIZED'
  | 'PERMISSION_DENIED'
  | 'NOT_FOUND'
  | 'CONFLICT'
  | 'VALIDATION_ERROR'
  | 'RATE_LIMITED'
  | 'DEPENDENCY_UNAVAILABLE'
  | 'SERVER_ERROR'
  | 'CONTRACT_MISMATCH'
  | 'UNKNOWN';

export interface ApiFieldError {
  field: string;
  message: string;
}

export interface ApiErrorOptions {
  kind: ApiErrorKind;
  message: string;
  status?: number;
  code?: string;
  traceId?: string;
  fieldErrors?: ApiFieldError[];
  retryable?: boolean;
  retryAfterMs?: number;
  cause?: unknown;
}

/**
 * Normalized frontend error class aligned with DocGen's RFC 9457 Problem Details
 * contract (docs/api/api-conventions.md §4). Callers should branch on `kind` and
 * the stable machine-readable `code`, never on human-readable message text.
 */
export class ApiError extends Error {
  readonly kind: ApiErrorKind;
  readonly status?: number;
  readonly code?: string;
  readonly traceId?: string;
  readonly fieldErrors: ApiFieldError[];
  readonly retryable: boolean;
  readonly retryAfterMs?: number;

  constructor(options: ApiErrorOptions) {
    super(options.message, { cause: options.cause });
    this.name = 'ApiError';
    this.kind = options.kind;
    this.status = options.status;
    this.code = options.code;
    this.traceId = options.traceId;
    this.fieldErrors = options.fieldErrors ?? [];
    this.retryAfterMs = options.retryAfterMs;
    this.retryable =
      options.retryable ??
      (options.kind === 'BACKEND_UNAVAILABLE' ||
        options.kind === 'OFFLINE' ||
        options.kind === 'SERVER_ERROR' ||
        options.kind === 'DEPENDENCY_UNAVAILABLE' ||
        options.kind === 'RATE_LIMITED');
  }
}

export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError;
}

export function classifyHttpStatus(status: number): ApiErrorKind {
  if (status === 401) return 'UNAUTHORIZED';
  if (status === 403) return 'PERMISSION_DENIED';
  if (status === 404) return 'NOT_FOUND';
  if (status === 408) return 'BACKEND_UNAVAILABLE';
  if (status === 409) return 'CONFLICT';
  if (status === 400 || status === 422) return 'VALIDATION_ERROR';
  if (status === 429) return 'RATE_LIMITED';
  if (status === 503) return 'DEPENDENCY_UNAVAILABLE';
  if (status >= 500) return 'SERVER_ERROR';
  return 'UNKNOWN';
}
