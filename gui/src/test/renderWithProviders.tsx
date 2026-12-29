import { QueryClient } from '@tanstack/react-query';
import { render, type RenderResult } from '@testing-library/react';
import type { ReactNode } from 'react';
import { MemoryRouter } from 'react-router-dom';
import { AppProviders } from '@/app/providers/AppProviders';
import type { UiPreferences } from '@/preferences/uiPreferences';
import type { DocGenApiClient } from '@/services/api/docgenClient';

export interface RenderWithProvidersOptions {
  apiClient: DocGenApiClient;
  initialEntries?: string[];
  initialPreferences?: Partial<UiPreferences>;
  enableRealtime?: boolean;
}

export function renderWithProviders(
  ui: ReactNode,
  options: RenderWithProvidersOptions,
): RenderResult & { queryClient: QueryClient } {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false, staleTime: 0 },
      mutations: { retry: false },
    },
  });

  const result = render(
    <MemoryRouter initialEntries={options.initialEntries ?? ['/overview']}>
      <AppProviders
        apiClient={options.apiClient}
        queryClient={queryClient}
        enableRealtime={options.enableRealtime ?? false}
        initialPreferences={options.initialPreferences}
      >
        {ui}
      </AppProviders>
    </MemoryRouter>,
  );

  return { ...result, queryClient };
}
