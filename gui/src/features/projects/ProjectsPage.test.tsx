import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';

function renderProjectsApp(initialRoute = '/projects') {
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
      <MemoryRouter initialEntries={[initialRoute]}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );
}

describe('Projects feature', () => {
  it('lists registered projects, filters by stack, and opens project context detail page', async () => {
    const user = userEvent.setup();
    renderProjectsApp('/projects');

    const main = screen.getByRole('main');
    expect(await within(main).findByRole('link', { name: 'docgen-core' })).toBeInTheDocument();
    expect(within(main).getByRole('link', { name: 'billing-service' })).toBeInTheDocument();

    // Filter by detected stack
    const searchInput = within(main).getByLabelText('Filter projects');
    await user.type(searchInput, 'FastAPI');

    expect(within(main).getByRole('link', { name: 'docgen-core' })).toBeInTheDocument();
    expect(within(main).queryByRole('link', { name: 'billing-service' })).not.toBeInTheDocument();

    // Navigate into project context page
    await user.click(within(main).getByRole('link', { name: 'docgen-core' }));

    expect(await within(main).findByRole('heading', { name: 'docgen-core', level: 1 })).toBeInTheDocument();
    expect(within(main).getByText('Backend Core')).toBeInTheDocument();
    expect(within(main).getByText('docgen-backend/')).toBeInTheDocument();
    expect(within(main).getByText('READ_ONLY')).toBeInTheDocument();
  });

  it('validates registration form with Zod and navigates to newly registered project context', async () => {
    const user = userEvent.setup();
    renderProjectsApp('/projects');

    await screen.findByText('docgen-core');
    await user.click(screen.getByRole('button', { name: /register project/i }));

    // Rejects invalid relative path before calling Backend
    await user.type(screen.getByLabelText('Project Name'), 'ledger-api');
    await user.type(screen.getByLabelText('Repository Path'), 'relative/ledger-api');
    await user.click(screen.getByRole('button', { name: /^register project$/i }));

    expect(
      await screen.findByText(/provide an absolute repository path/i),
    ).toBeInTheDocument();

    // Accepts valid absolute path and transitions to the new project's context page
    const pathInput = screen.getByLabelText('Repository Path');
    await user.clear(pathInput);
    await user.type(pathInput, '/workspace/acme/ledger-api');
    await user.click(screen.getByRole('button', { name: /^register project$/i }));

    await waitFor(() => {
      expect(screen.getByRole('heading', { name: 'ledger-api', level: 1 })).toBeInTheDocument();
    });
    expect(screen.getByText('Architecture not analyzed yet')).toBeInTheDocument();
  });
});
