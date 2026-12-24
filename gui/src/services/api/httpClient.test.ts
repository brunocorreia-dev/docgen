import { describe, expect, it, vi } from 'vitest';
import { z } from 'zod';
import { resolveRuntimeConfig } from './config';
import { ApiError } from './errors';
import { HttpClient } from './httpClient';

describe('resolveRuntimeConfig', () => {
  it('defaults to live mode and same-origin baseUrl for local proxy and Java static hosting', () => {
    const config = resolveRuntimeConfig({});
    expect(config.dataMode).toBe('live');
    expect(config.baseUrl).toBe('');
  });

  it('allows explicit demo mode only outside production builds', () => {
    const devConfig = resolveRuntimeConfig({
      PROD: false,
      VITE_DOCGEN_DATA_MODE: 'demo',
      VITE_DOCGEN_API_BASE_URL: 'http://127.0.0.1:9090/',
    });
    expect(devConfig.dataMode).toBe('demo');
    expect(devConfig.baseUrl).toBe('http://127.0.0.1:9090');

    const prodConfig = resolveRuntimeConfig({
      PROD: true,
      VITE_DOCGEN_DATA_MODE: 'demo',
    });
    expect(prodConfig.dataMode).toBe('live');
  });
});

describe('HttpClient', () => {
  it('validates successful JSON responses against the provided Zod schema', async () => {
    const schema = z.object({ status: z.literal('UP'), version: z.string() });
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(JSON.stringify({ status: 'UP', version: '0.2.0' }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }),
    );

    const client = new HttpClient({
      baseUrl: 'http://127.0.0.1:8080',
      fetchImpl: fetchMock,
    });

    const data = await client.request('/api/v1/health', { schema });
    expect(data).toEqual({ status: 'UP', version: '0.2.0' });
    expect(fetchMock).toHaveBeenCalledWith(
      'http://127.0.0.1:8080/api/v1/health',
      expect.objectContaining({ method: 'GET' }),
    );
  });

  it('classifies network failures as BACKEND_UNAVAILABLE', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockRejectedValue(new TypeError('Failed to fetch'));

    const client = new HttpClient({
      baseUrl: 'http://127.0.0.1:8080',
      fetchImpl: fetchMock,
    });

    await expect(client.request('/api/v1/overview')).rejects.toMatchObject({
      name: 'ApiError',
      kind: 'BACKEND_UNAVAILABLE',
      retryable: true,
    });
  });

  it('classifies HTTP 403 as PERMISSION_DENIED and 422 as VALIDATION_ERROR', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({ code: 'WRITE_NOT_ALLOWED', message: 'Repository is read-only.' }),
          { status: 403 },
        ),
      )
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({ code: 'INVALID_PATH', message: 'Path must be absolute.' }),
          { status: 422 },
        ),
      );

    const client = new HttpClient({
      baseUrl: 'http://127.0.0.1:8080',
      fetchImpl: fetchMock,
    });

    await expect(client.request('/api/v1/projects')).rejects.toMatchObject({
      kind: 'PERMISSION_DENIED',
      status: 403,
      code: 'WRITE_NOT_ALLOWED',
      retryable: false,
    });

    await expect(client.request('/api/v1/projects', { method: 'POST', body: {} })).rejects.toMatchObject({
      kind: 'VALIDATION_ERROR',
      status: 422,
      code: 'INVALID_PATH',
      retryable: false,
    });
  });

  it('parses RFC 9457 Problem Details envelopes including traceId, fieldErrors, and 503 classification', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            type: 'https://docgen.local/problems/validation-failed',
            title: 'Invalid request',
            status: 400,
            detail: 'One or more fields are invalid.',
            code: 'VALIDATION_FAILED',
            traceId: '6f1c2a9e0b7d4e33',
            errors: [{ field: 'path', message: 'must be an existing directory' }],
          }),
          {
            status: 400,
            headers: { 'Content-Type': 'application/problem+json' },
          },
        ),
      )
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            type: 'https://docgen.local/problems/dependency-unavailable',
            title: 'Dependency unavailable',
            status: 503,
            detail: 'Ollama is not running on 127.0.0.1:11434.',
            code: 'DEPENDENCY_UNAVAILABLE',
            traceId: 'ab12cd34',
          }),
          { status: 503, headers: { 'Content-Type': 'application/problem+json' } },
        ),
      );

    const client = new HttpClient({
      baseUrl: 'http://127.0.0.1:8080',
      fetchImpl: fetchMock,
    });

    await expect(client.request('/api/v1/projects', { method: 'POST', body: {} })).rejects.toMatchObject({
      kind: 'VALIDATION_ERROR',
      status: 400,
      code: 'VALIDATION_FAILED',
      traceId: '6f1c2a9e0b7d4e33',
      message: 'One or more fields are invalid.',
      fieldErrors: [{ field: 'path', message: 'must be an existing directory' }],
      retryable: false,
    });

    await expect(client.request('/api/v1/agents')).rejects.toMatchObject({
      kind: 'DEPENDENCY_UNAVAILABLE',
      status: 503,
      code: 'DEPENDENCY_UNAVAILABLE',
      traceId: 'ab12cd34',
      retryable: true,
    });
  });

  it('classifies schema mismatches as CONTRACT_MISMATCH', async () => {
    const schema = z.object({ status: z.literal('UP') });
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(JSON.stringify({ unexpected: true }), { status: 200 }),
    );

    const client = new HttpClient({
      baseUrl: 'http://127.0.0.1:8080',
      fetchImpl: fetchMock,
    });

    try {
      await client.request('/api/v1/health', { schema });
      expect.unreachable('Expected CONTRACT_MISMATCH error');
    } catch (error) {
      expect(error).toBeInstanceOf(ApiError);
      expect((error as ApiError).kind).toBe('CONTRACT_MISMATCH');
      expect((error as ApiError).retryable).toBe(false);
    }
  });

  it('parses Retry-After headers on 429/503 responses and classifies HTTP 408 as retryable', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ detail: 'Rate limited.' }), {
          status: 429,
          headers: { 'Retry-After': '7' },
        }),
      )
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ detail: 'Request timed out.' }), {
          status: 408,
        }),
      );

    const client = new HttpClient({
      baseUrl: 'http://127.0.0.1:8080',
      fetchImpl: fetchMock,
    });

    await expect(client.request('/api/v1/projects/p1/analyses/a1')).rejects.toMatchObject({
      kind: 'RATE_LIMITED',
      status: 429,
      retryable: true,
      retryAfterMs: 7_000,
    });

    await expect(client.request('/api/v1/projects/p1/analyses/a1')).rejects.toMatchObject({
      kind: 'BACKEND_UNAVAILABLE',
      status: 408,
      retryable: true,
    });
  });
});
