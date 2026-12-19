import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { DEMO_OVERVIEW_SNAPSHOT } from '@/services/mocks/demoFixtures';
import { createStubLiveClient } from '@/test/stubClient';
import { ApiError } from './errors';
import { extractLaunchCodeFromHash, stripLaunchCodeFromLocation } from './session';

describe('Local GUI session launch-code exchange (frontend-integration.md §1)', () => {
  afterEach(() => {
    window.history.replaceState(null, '', '/');
  });

  it('extracts launch code from URL fragment and strips it without storing anything in browser storage', () => {
    expect(extractLaunchCodeFromHash('#code=8fQk2pX0bJt3Zr9wLmVn4A')).toBe(
      '8fQk2pX0bJt3Zr9wLmVn4A',
    );
    expect(extractLaunchCodeFromHash('#view=tasks&code=abc1234567890123')).toBe(
      'abc1234567890123',
    );
    expect(extractLaunchCodeFromHash('')).toBeNull();
    expect(extractLaunchCodeFromHash('#other=1')).toBeNull();

    window.history.replaceState(null, '', '/overview#code=8fQk2pX0bJt3Zr9wLmVn4A');
    stripLaunchCodeFromLocation(window);
    expect(window.location.hash).toBe('');
    expect(window.location.pathname).toBe('/overview');
  });

  it('exchanges #code=... once on startup and loads Overview without persisting tokens', async () => {
    window.history.replaceState(null, '', '/#code=8fQk2pX0bJt3Zr9wLmVn4A');
    const createSession = vi.fn().mockResolvedValue(undefined);
    const getOverview = vi.fn().mockResolvedValue({
      data: DEMO_OVERVIEW_SNAPSHOT,
      source: 'live',
    });

    const apiClient = createStubLiveClient({
      mode: 'live',
      baseUrl: '',
      createSession,
      getOverview,
    });
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

    render(
      <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/overview']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    await waitFor(() => {
      expect(createSession).toHaveBeenCalledTimes(1);
      expect(createSession).toHaveBeenCalledWith('8fQk2pX0bJt3Zr9wLmVn4A');
    });

    // Hash code must be removed from the address bar immediately
    expect(window.location.hash).toBe('');
    expect(await screen.findByRole('heading', { name: 'Overview', level: 1 })).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: /end session/i })).toBeInTheDocument();
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.length).toBe(0);
  });

  it('renders SessionExpiredState prompting `docgen ui` when launch code is rejected with 401', async () => {
    window.history.replaceState(null, '', '/#code=expired-launch-code-12345');
    const createSession = vi.fn().mockRejectedValue(
      new ApiError({
        kind: 'UNAUTHORIZED',
        status: 401,
        code: 'UNAUTHENTICATED',
        traceId: 'trace-401-xyz',
        message: 'Launch code expired or already used.',
        retryable: false,
      }),
    );

    const apiClient = createStubLiveClient({
      mode: 'live',
      baseUrl: '',
      createSession,
    });
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

    render(
      <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/overview']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    expect(await screen.findByText('Launch Code Rejected or Expired')).toBeInTheDocument();
    expect(screen.getByText('docgen ui')).toBeInTheDocument();
    expect(screen.getByText(/trace-401-xyz/i)).toBeInTheDocument();
    // Never render a password login form
    expect(screen.queryByLabelText(/password/i)).not.toBeInTheDocument();
  });
});
