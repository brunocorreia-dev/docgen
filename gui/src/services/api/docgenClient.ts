import {
  OverviewSnapshotSchema,
  type DataMode,
  type OverviewSnapshot,
} from '@/types/domain';
import { DEMO_OVERVIEW_SNAPSHOT } from '@/services/mocks/demoFixtures';
import type { ApiRuntimeConfig } from './config';
import { HttpClient } from './httpClient';

export interface DataEnvelope<T> {
  data: T;
  source: DataMode;
}

export interface DocGenApiClient {
  readonly mode: DataMode;
  readonly baseUrl: string;
  getOverview(signal?: AbortSignal): Promise<DataEnvelope<OverviewSnapshot>>;
}

/**
 * Live HTTP implementation aligned with the proposed Backend REST paths
 * documented in docs/frontend/api-integration.md. Paths and schemas will be
 * aligned verbatim once docs/api/openapi.yaml is published.
 */
class HttpDocGenClient implements DocGenApiClient {
  readonly mode: DataMode = 'live';
  readonly baseUrl: string;
  private readonly http: HttpClient;

  constructor(config: ApiRuntimeConfig, fetchImpl?: typeof fetch) {
    this.baseUrl = config.baseUrl;
    this.http = new HttpClient({
      baseUrl: config.baseUrl,
      timeoutMs: config.requestTimeoutMs,
      fetchImpl,
    });
  }

  async getOverview(signal?: AbortSignal): Promise<DataEnvelope<OverviewSnapshot>> {
    const data = await this.http.request<OverviewSnapshot>('/api/v1/overview', {
      method: 'GET',
      signal,
      schema: OverviewSnapshotSchema,
    });
    return { data, source: 'live' };
  }
}

/**
 * Explicit development-only demo client. Never pretends to be live data.
 */
class DemoDocGenClient implements DocGenApiClient {
  readonly mode: DataMode = 'demo';
  readonly baseUrl: string;

  constructor(config: ApiRuntimeConfig) {
    this.baseUrl = config.baseUrl;
  }

  async getOverview(): Promise<DataEnvelope<OverviewSnapshot>> {
    return {
      data: DEMO_OVERVIEW_SNAPSHOT,
      source: 'demo',
    };
  }
}

export function createDocGenClient(
  config: ApiRuntimeConfig,
  fetchImpl?: typeof fetch,
): DocGenApiClient {
  if (config.dataMode === 'demo') {
    return new DemoDocGenClient(config);
  }
  return new HttpDocGenClient(config, fetchImpl);
}
