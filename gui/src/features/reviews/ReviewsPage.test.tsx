import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';

function renderReviewsApp(initialRoute = '/reviews') {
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

describe('Reviews feature', () => {
  it('filters reviews by verdict and renders severity-ordered findings with visual hierarchy', async () => {
    const user = userEvent.setup();
    renderReviewsApp('/reviews');

    const main = screen.getByRole('main');
    expect(await within(main).findByRole('link', { name: 'REV-021' })).toBeInTheDocument();
    expect(within(main).getByRole('link', { name: 'REV-020' })).toBeInTheDocument();

    // Filter by CHANGES_REQUESTED verdict
    await user.selectOptions(
      within(main).getByLabelText('Filter by review verdict'),
      'CHANGES_REQUESTED',
    );
    await waitFor(() => {
      expect(within(main).queryByRole('link', { name: 'REV-020' })).not.toBeInTheDocument();
    });

    // Open review detail report
    await user.click(within(main).getByRole('link', { name: 'REV-021' }));

    expect(
      await within(main).findByRole('heading', { name: /Review REV-021/i, level: 1 }),
    ).toBeInTheDocument();

    // Findings are ordered CRITICAL -> WARNING -> OBSERVATION
    const findingsList = within(main).getByRole('list', { name: /review findings/i });
    const severities = within(findingsList)
      .getAllByRole('listitem')
      .map((item) => item.getAttribute('data-finding-severity'));
    expect(severities).toEqual(['CRITICAL', 'WARNING', 'OBSERVATION']);

    // Filter findings to CRITICAL only
    await user.click(within(main).getByRole('button', { name: 'CRITICAL' }));
    const criticalOnly = within(findingsList).getAllByRole('listitem');
    expect(criticalOnly).toHaveLength(1);
    expect(criticalOnly[0]).toHaveTextContent(/Operation lock held past cancellation/i);
  });
});
