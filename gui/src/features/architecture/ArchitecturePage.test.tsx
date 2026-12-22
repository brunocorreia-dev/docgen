import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';

function renderArchitectureApp() {
  const apiClient = createDocGenClient({
    baseUrl: 'http://127.0.0.1:8080',
    dataMode: 'demo',
    requestTimeoutMs: 5_000,
  });
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  return render(
    <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
      <MemoryRouter initialEntries={['/architecture']}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );
}

describe('Architecture feature', () => {
  it('renders analyzed components, filters relationships on selection, and never fabricates data for unanalyzed projects', async () => {
    const user = userEvent.setup();
    renderArchitectureApp();

    const main = screen.getByRole('main');
    expect(
      await within(main).findByRole('button', { name: /DocGen Backend Core/i }),
    ).toBeInTheDocument();
    expect(within(main).getByRole('button', { name: /DocGen AI Engine/i })).toBeInTheDocument();

    // Selecting Local Web GUI narrows relationships strictly to edges touching that component
    await user.click(within(main).getByRole('button', { name: /Local Web GUI/i }));
    const relList = within(main).getByRole('list', { name: /component relationships/i });
    expect(within(relList).getAllByRole('listitem')).toHaveLength(1);
    expect(within(relList).getByText('CONSUMES_API')).toBeInTheDocument();

    // Switch to unanalyzed project -> must show transparent empty state with zero fabricated components
    await user.selectOptions(
      within(main).getByLabelText('Select project for architecture'),
      'proj-billing-api',
    );

    await waitFor(() => {
      expect(within(main).getByText('Architecture data not available yet')).toBeInTheDocument();
    });
    expect(within(main).queryByText('DocGen Backend Core')).not.toBeInTheDocument();
  });

  it('searches project code snippets via B6 snippet search panel', async () => {
    const user = userEvent.setup();
    renderArchitectureApp();

    const main = screen.getByRole('main');
    const searchInput = await within(main).findByLabelText(/search project code snippets/i);
    await user.type(searchInput, 'architecture');
    await user.click(within(main).getByRole('button', { name: /search snippets/i }));

    expect(
      await within(main).findByRole('list', { name: /matched code snippets/i }),
    ).toBeInTheDocument();
  });
});
