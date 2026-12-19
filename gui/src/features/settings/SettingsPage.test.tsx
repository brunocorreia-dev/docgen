import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';

function renderSettingsDemo() {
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
      <MemoryRouter initialEntries={['/settings']}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );
}

describe('Settings feature', () => {
  it('organizes settings into all 7 categories, saves editable preferences via Backend, and enforces read-only system invariants', async () => {
    const user = userEvent.setup();
    renderSettingsDemo();

    const main = screen.getByRole('main');
    const nav = await within(main).findByRole('navigation', { name: /settings categories/i });

    for (const label of [
      'General',
      'Projects',
      'Memory',
      'Models',
      'Agents',
      'Interface',
      'System',
    ]) {
      expect(within(nav).getByRole('button', { name: new RegExp(label, 'i') })).toBeInTheDocument();
    }

    // Security notice about zero sensitive storage in browser
    expect(within(main).getByText(/Zero sensitive secrets are stored in the browser/i)).toBeInTheDocument();

    // Update editable General locale setting and save via Backend
    const localeSelect = within(main).getByLabelText('Interface Language');
    await user.selectOptions(localeSelect, 'pt-BR');

    const saveButton = within(main).getByRole('button', { name: /save changes/i });
    expect(saveButton).toBeEnabled();
    await user.click(saveButton);

    await waitFor(() => {
      expect(within(main).getByText(/Settings saved via DocGen Backend/i)).toBeInTheDocument();
    });

    // Switch to System category and confirm read-only security invariants
    await user.click(within(nav).getByRole('button', { name: /System/i }));
    expect(within(main).getByLabelText('Local API Bind Address')).toBeDisabled();
    expect(within(main).getByLabelText('External Telemetry / Analytics')).toBeDisabled();
  });
});
