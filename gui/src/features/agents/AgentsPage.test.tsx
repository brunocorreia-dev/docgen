import { QueryClient } from '@tanstack/react-query';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';
import { ApiError } from '@/services/api/errors';
import { createStubLiveClient } from '@/test/stubClient';
import { AGENT_ROLES } from '@/types/domain';

function renderAgentsApp() {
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
      <MemoryRouter initialEntries={['/agents']}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );
}

describe('Agents feature', () => {
  it('displays all 7 specialized agents, defaults to active Reviewer, and shows IDLE agents accurately without fake work', async () => {
    const user = userEvent.setup();
    renderAgentsApp();

    const main = screen.getByRole('main');
    const roster = await within(main).findByRole('list', { name: /registered agents/i });

    // All 7 expected DocGen agents must appear in the roster
    for (const role of AGENT_ROLES) {
      expect(within(roster).getByText(role)).toBeInTheDocument();
    }

    // Header reflects true runtime counts (only 1 working in demo fixture, never faking activity)
    expect(within(main).getByText('7/7 available')).toBeInTheDocument();
    expect(within(main).getByText('1 working')).toBeInTheDocument();

    // Active Reviewer is selected by default, linking to real task/execution and showing capabilities
    expect(within(main).getByText('VERIFY_CRITERIA')).toBeInTheDocument();
    expect(within(main).getByRole('link', { name: 'Task TSK-041' })).toBeInTheDocument();
    expect(within(main).getAllByRole('link', { name: 'EXE-109' }).length).toBeGreaterThanOrEqual(1);

    // Selecting an IDLE agent (Planner) explicitly reports idle state and shows its capabilities + history
    await user.click(within(roster).getByRole('button', { name: /Planner/i }));

    expect(
      within(main).getByText(/Idle — no active execution assigned by the Backend/i),
    ).toBeInTheDocument();
    expect(within(main).getByText('PROPOSE_PLAN')).toBeInTheDocument();
    expect(
      within(main).getByText(/Generated plan v2 with 4 steps and 3 acceptance criteria/i),
    ).toBeInTheDocument();
  });

  it('displays an honest B7 planned notice when Backend B4 returns 404 for GET /api/v1/agents', async () => {
    const liveClient = createStubLiveClient({
      mode: 'live',
      baseUrl: '',
      listAgents: vi.fn().mockRejectedValue(
        new ApiError({
          kind: 'NOT_FOUND',
          status: 404,
          code: 'NOT_FOUND',
          message: 'Planned for phase B7',
          retryable: false,
        }),
      ),
    });
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

    render(
      <AppProviders apiClient={liveClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/agents']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    expect(
      await screen.findByText(/Agent runtime endpoint planned for Backend phase B7/i),
    ).toBeInTheDocument();
  });
});
