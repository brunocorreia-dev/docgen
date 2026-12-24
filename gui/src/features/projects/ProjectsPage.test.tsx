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

    // Rename project via PATCH
    await user.click(screen.getByRole('button', { name: /rename/i }));
    const renameInput = screen.getByLabelText('New Project Name');
    await user.clear(renameInput);
    await user.type(renameInput, 'ledger-core');
    await user.click(screen.getByRole('button', { name: /save name/i }));

    expect(
      await screen.findByRole('heading', { name: 'ledger-core', level: 1 }),
    ).toBeInTheDocument();

    // Enable write policy with explicit confirmation
    await user.click(screen.getByRole('button', { name: /allow writes/i }));
    expect(screen.getByText(/allow approved writes to this repository/i)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /enable writes/i }));
    expect(await screen.findByText('WRITE_ALLOWED')).toBeInTheDocument();

    // Remove newly created project (no active tasks) and navigate back to Projects list
    await user.click(screen.getByRole('button', { name: /^remove$/i }));
    expect(screen.getByText(/no files inside the repository on disk are ever deleted/i)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /remove project/i }));

    expect(await screen.findByRole('heading', { name: 'Projects', level: 1 })).toBeInTheDocument();
  });

  it('refuses removing a project with active tasks and displays 409 TASK_ACTIVE guidance', async () => {
    const user = userEvent.setup();
    renderProjectsApp('/projects/proj-docgen-core');

    expect(
      await screen.findByRole('heading', { name: 'docgen-core', level: 1 }),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^remove$/i }));
    await user.click(screen.getByRole('button', { name: /remove project/i }));

    expect(await screen.findByText(/has active tasks/i)).toBeInTheDocument();
    expect(screen.getByText(/code: task_active/i)).toBeInTheDocument();
  });

  it('displays read-only declared project commands with CLI-only notice and zero write controls', async () => {
    renderProjectsApp('/projects/proj-docgen-core');

    const main = screen.getByRole('main');
    expect(await within(main).findByRole('heading', { name: 'docgen-core', level: 1 })).toBeInTheDocument();

    const commandsList = await within(main).findByRole('list', {
      name: /declared project commands/i,
    });
    expect(within(commandsList).getByText('./mvnw -q test')).toBeInTheDocument();
    expect(within(commandsList).getByText('VERIFICATION')).toBeInTheDocument();
    expect(within(commandsList).getByText('REQUIRES APPROVAL')).toBeInTheDocument();
    expect(within(main).getByText('COMMANDS ENABLED')).toBeInTheDocument();
    expect(within(main).getByText(/403 TOKEN_REQUIRED/i)).toBeInTheDocument();

    // Ensure strictly zero write buttons exist inside the Declared Commands panel
    const commandsSection = commandsList.closest('section');
    expect(commandsSection).not.toBeNull();
    expect(within(commandsSection!).queryAllByRole('button')).toHaveLength(0);
    expect(within(commandsSection!).queryAllByRole('textbox')).toHaveLength(0);
  });
});
