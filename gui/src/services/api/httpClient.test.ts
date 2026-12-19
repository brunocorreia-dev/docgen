import { describe, expect, it, vi } from 'vitest';
import { z } from 'zod';
import { resolveRuntimeConfig } from './config';
import { ApiError } from './errors';
import { HttpClient } from './httpClient';

describe('resolveRuntimeConfig', () => {
  it('defaults to live mode and loopback baseUrl', () => {
    const config = resolveRuntimeConfig({});
    expect(config.dataMode).toBe('live');
    expect(config.baseUrl).toBe('http://127.0.0.1:8080');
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
});
