import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';

function renderDocsApp(initialRoute = '/documentation') {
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

describe('Documentation feature', () => {
  it('lists and searches documents, renders Markdown safely without external images, and enforces read-only mode', async () => {
    const user = userEvent.setup();
    renderDocsApp();

    const main = screen.getByRole('main');
    expect(
      await within(main).findByRole('heading', { name: 'DocGen Architecture Overview', level: 1 }),
    ).toBeInTheDocument();

    // Read-only badge shown and no textarea/editor inputs exposed
    expect(within(main).getByText('READ_ONLY')).toBeInTheDocument();
    expect(main.querySelector('textarea')).toBeNull();

    // External image in DOC-001 must be blocked by SafeMarkdown (D-13)
    expect(main.querySelector('img')).toBeNull();
    expect(
      within(main).getByText(/\[image not loaded: External diagram blocked/i),
    ).toBeInTheDocument();

    // References panel displays linked contracts and ADRs
    expect(within(main).getByText('Engine API Contract v1.4')).toBeInTheDocument();

    // Search filters the document list and allows switching documents
    await user.type(within(main).getByLabelText('Search Documents'), 'Billing');
    await waitFor(() => {
      const list = within(main).getByRole('list', { name: /document list/i });
      expect(within(list).getByText('Billing Service README')).toBeInTheDocument();
      expect(within(list).queryByText('DocGen Architecture Overview')).not.toBeInTheDocument();
    });
  });
});
