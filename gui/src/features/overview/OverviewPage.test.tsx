import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { ConfirmDialog } from '@/components/ui/ConfirmDialog';
import { createDocGenClient, type DocGenApiClient } from '@/services/api/docgenClient';
import { ApiError } from '@/services/api/errors';

function createTestQueryClient() {
  return new QueryClient({
    defaultOptions: {
      queries: {
        retry: false,
      },
    },
  });
}

function renderApp(options: {
  initialRoute?: string;
  apiClient: DocGenApiClient;
}) {
  return render(
    <AppProviders
      apiClient={options.apiClient}
      queryClient={createTestQueryClient()}
      enableRealtime={false}
    >
      <MemoryRouter initialEntries={[options.initialRoute ?? '/overview']}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );
}

describe('DocGen GUI Stage 1 — AppShell, Navigation, Overview and States', () => {
  it('renders explicit Demo Mode banner, all 7 agents, H2 vs Obsidian memory distinction, and project scoping', async () => {
    const user = userEvent.setup();
    const demoClient = createDocGenClient({
      baseUrl: 'http://127.0.0.1:8080',
      dataMode: 'demo',
      requestTimeoutMs: 5_000,
    });

    renderApp({ apiClient: demoClient });

    expect(screen.getByRole('status', { name: /demonstration mode active/i })).toBeInTheDocument();
    expect(await screen.findByText('TSK-042')).toBeInTheDocument();

    // Verify H2 operational memory vs optional Obsidian vault distinction
    expect(screen.getByText('H2 · Operational')).toBeInTheDocument();
    expect(screen.getByText('Vault · Markdown')).toBeInTheDocument();
    expect(screen.getByText(/Obsidian \(optional\)/i)).toBeInTheDocument();

    // Verify all 7 specialized agents are represented
    for (const agentName of [
      'Orchestrator',
      'Planner',
      'Executor',
      'Reviewer',
      'Debugger',
      'Documenter',
      'Memory Agent',
    ]) {
      expect(screen.getAllByText(agentName).length).toBeGreaterThan(0);
    }

    // Scope workspace to billing-service project and verify tasks filter accordingly
    const selector = screen.getByLabelText('Current Project');
    await user.selectOptions(selector, 'proj-billing-api');

    await waitFor(() => {
      expect(screen.queryByText('TSK-042')).not.toBeInTheDocument();
    });
    expect(screen.getByText('TSK-038')).toBeInTheDocument();
  });

function createStubLiveClient(
  getOverview: DocGenApiClient['getOverview'],
): DocGenApiClient {
  const unimplemented = () => Promise.reject(new Error('Not used in this test'));
  return {
    mode: 'live',
    baseUrl: 'http://127.0.0.1:8080',
    getOverview,
    listProjects: unimplemented,
    getProject: unimplemented,
    registerProject: unimplemented,
    listTasks: unimplemented,
    getTask: unimplemented,
    approveTask: unimplemented,
    cancelTask: unimplemented,
    resumeTask: unimplemented,
    listExecutions: unimplemented,
    getExecution: unimplemented,
    listAgents: unimplemented,
  };
}

  it('shows BackendUnavailableState in live mode when the local backend cannot be reached', async () => {
    const failingClient = createStubLiveClient(
      vi.fn().mockRejectedValue(
        new ApiError({
          kind: 'BACKEND_UNAVAILABLE',
          message: 'Unable to reach the local DocGen backend.',
          code: 'CONNECTION_REFUSED',
        }),
      ),
    );

    renderApp({ apiClient: failingClient });

    expect(
      await screen.findByText('Local DocGen Backend Unavailable'),
    ).toBeInTheDocument();
    expect(screen.queryByRole('status', { name: /demonstration mode active/i })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /reconnect/i })).toBeInTheDocument();
  });

  it('renders LoadingState while overview query is pending', () => {
    const pendingClient = createStubLiveClient(() => new Promise(() => undefined));

    renderApp({ apiClient: pendingClient });

    expect(screen.getByRole('status', { name: /loading workspace overview/i })).toHaveAttribute(
      'aria-busy',
      'true',
    );
  });

  it('navigates across sidebar groups and updates breadcrumbs transparently', async () => {
    const user = userEvent.setup();
    const demoClient = createDocGenClient({
      baseUrl: 'http://127.0.0.1:8080',
      dataMode: 'demo',
      requestTimeoutMs: 5_000,
    });

    renderApp({ apiClient: demoClient });
    await screen.findByText('TSK-042');

    await user.click(screen.getByRole('link', { name: 'Memory' }));

    expect(await screen.findByRole('heading', { name: 'Memory', level: 1 })).toBeInTheDocument();
    expect(screen.getByText(/Roadmap Stage 5/i)).toBeInTheDocument();
    expect(screen.getByText('GET /api/v1/memory/status')).toBeInTheDocument();
  });

  it('requires explicit confirmation in ConfirmDialog before invoking onConfirm', async () => {
    const user = userEvent.setup();
    const onConfirm = vi.fn();
    const onOpenChange = vi.fn();

    render(
      <ConfirmDialog
        open
        onOpenChange={onOpenChange}
        title="Approve task plan?"
        description="This action allows the Executor agent to apply the approved plan."
        confirmLabel="Approve plan"
        onConfirm={onConfirm}
      />,
    );

    expect(screen.getByText('Approve task plan?')).toBeInTheDocument();
    expect(onConfirm).not.toHaveBeenCalled();

    await user.click(screen.getByRole('button', { name: 'Approve plan' }));
    expect(onConfirm).toHaveBeenCalledTimes(1);
  });
});
